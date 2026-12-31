package tv.bbll.revive.ui.fragment

import android.app.Dialog
import android.os.Bundle
import android.util.SparseArray
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentStatePagerAdapter
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.viewpager.widget.ViewPager
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import tv.bbll.revive.data.card
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.model.live.LiveRoomItem
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.FollowingLive
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.LiveCategoryDetailListWrapper
import tv.bbll.revive.network.response.LiveListWrapper
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.dialog.LiveRoomDialog
import tv.bbll.revive.ui.view.GridFocusRecyclerView
import tv.bbll.revive.ui.view.GridPaging
import tv.bbll.revive.ui.view.RefreshSpinnerOverlay

private const val FOLLOWING = -1L

class LiveFragment : Fragment(), tv.bbll.revive.ui.view.Refreshable {

    private lateinit var viewPager: ViewPager
    private var roomDialog: Dialog? = null

    private val appState: AppState by inject()
    private val areas = listOf(
        "我的关注" to FOLLOWING,
        "推荐" to 0L,
        "网游" to 2L,
        "手游" to 3L,
        "单机游戏" to 6L,
        "娱乐" to 1L,
        "电台" to 5L,
        "虚拟主播" to 9L,
        "生活" to 10L,
        "知识" to 11L,
        "赛事" to 13L
    )

    private val registeredFragments = SparseArray<LiveCategoryFeedFragment>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_live, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val tabLayout = view.findViewById<TabLayout>(R.id.tabLayout)
        viewPager = view.findViewById(R.id.viewPager)
        view.findViewById<View>(R.id.open_room).setOnClickListener {
            if (roomDialog?.isShowing != true) {
                roomDialog = LiveRoomDialog.show(requireContext()) { id ->
                    (activity as? MainActivity)?.openLivePlayer(id, "直播间 $id")
                }
            }
        }

        viewPager.adapter = object : FragmentStatePagerAdapter(
            childFragmentManager,
            BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT
        ) {
            override fun getCount(): Int = areas.size
            override fun getItem(position: Int): Fragment =
                LiveCategoryFeedFragment.newInstance(areas[position].second)

            override fun getPageTitle(position: Int): CharSequence = areas[position].first

            override fun instantiateItem(container: ViewGroup, position: Int): Any {
                val f = super.instantiateItem(container, position) as LiveCategoryFeedFragment
                registeredFragments.put(position, f)
                return f
            }

            override fun destroyItem(container: ViewGroup, position: Int, `object`: Any) {
                registeredFragments.remove(position)
                super.destroyItem(container, position, `object`)
            }
        }
        viewPager.offscreenPageLimit = 1
        // On cold start the profile request may still be pending. The live API verifies the session.
        if (appState.userMid <= 0L) viewPager.setCurrentItem(1, false)
        tabLayout.setupWithViewPager(viewPager)
        val tabs = tabLayout.getChildAt(0) as? ViewGroup
        for (index in areas.indices) {
            tabs?.getChildAt(index)?.setOnKeyListener { _, key, event ->
                if (key == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN && index == viewPager.currentItem) {
                    registeredFragments[index]?.enter() == true
                } else false
            }
        }
        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {}
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {
                refreshCurrentPage()
            }
        })
    }

    override fun onDestroyView() {
        roomDialog?.dismiss()
        roomDialog = null
        registeredFragments.clear()
        super.onDestroyView()
    }

    private fun focusCurrentTab() {
        val tabs = view?.findViewById<TabLayout>(R.id.tabLayout)?.getChildAt(0) as? ViewGroup
        tabs?.getChildAt(viewPager.currentItem)?.requestFocus()
    }

    override fun refreshCurrentPage() {
        if (!isAdded || !::viewPager.isInitialized) return
        registeredFragments.get(viewPager.currentItem)?.refresh()
    }

    class LiveCategoryFeedFragment : Fragment() {

        private val networkManager: NetworkManager by inject()
        private val appState: AppState by inject()
        private val api: BiliExtApi by inject()
        private lateinit var recyclerView: GridFocusRecyclerView
        private lateinit var paging: GridPaging
        private val seen = mutableSetOf<Long>()
        private var generation = 0
        private lateinit var adapter: VideoGridAdapter
        private var strip: FeedStrip? = null

        private var parentAreaId: Long = 0L
        private var nextPage = 1
        private var loading = false
        private var initialized = false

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
            parentAreaId = arguments?.getLong(ARG_PARENT_ID, 0L) ?: 0L

            recyclerView = view.findViewById(R.id.recyclerView)
            recyclerView.onTopEdgeEscape = { (parentFragment as? LiveFragment)?.focusCurrentTab() }
            recyclerView.layoutManager = GridLayoutManager(requireContext(), 4)
            recyclerView.setHasFixedSize(true)
            recyclerView.setItemViewCacheSize(16)
            adapter = VideoGridAdapter(onLongClick = { item ->
                roomOptions(item)
                true
            }) { item ->
                (activity as? MainActivity)?.openLivePlayer(item.roomId, item.title, item.upName, item.upMid, adapter.snapshot())
            }
            recyclerView.adapter = adapter
            paging = GridPaging(recyclerView) { loadRooms(append = true) }
            if (parentAreaId == FOLLOWING || parentAreaId == 0L) {
                strip = FeedStrip(recyclerView) { (parentFragment as? LiveFragment)?.focusCurrentTab() }
                (activity as? MainActivity)?.library?.liveChanges?.observe(viewLifecycleOwner) { showTools() }
                showTools()
            }
        }

        private fun showTools() {
            val host = activity as? MainActivity ?: return
            fun open(key: String) = pickRooms(key) { list, item ->
                host.openLivePlayer(item.roomId, item.title, item.upName, item.upMid, list)
            }
            val pins = host.library.list("pinned")
            strip?.show("", listOf("常看置顶  ${pins.size}" to { open("pinned") },
                "最近直播" to { open("recent") }, "开播提醒" to { reminders() }) + pins.take(6).map { item ->
                item.owner.ifBlank { item.title } to { host.openLivePlayer(item.room, item.title, item.owner, item.mid, pins.map { it.card() }) }
            })
        }

        override fun onResume() {
            super.onResume()
            // ViewPager creates adjacent pages in STARTED. Only fetch the selected area.
            if (!initialized) refresh()
        }

        override fun onDestroyView() {
            strip = null
            generation++
            initialized = false
            loading = false
            RefreshSpinnerOverlay.hide(view)
            super.onDestroyView()
        }

        fun enter() = view != null && paging.enter()

        fun refresh() {
            if (view == null || loading) return
            initialized = true
            nextPage = 1
            seen.clear()
            recyclerView.lastAdapterPos = 0
            recyclerView.scrollToPosition(0)
            loadRooms(append = false)
        }

        private fun loadRooms(append: Boolean) {
            if (loading || view == null) return
            loading = true
            val token = ++generation
            val following = parentAreaId == FOLLOWING
            val owner = appState.userMid
            val client = networkManager.httpClient
            val page = nextPage
            paging.loading(append)
            if (!append) RefreshSpinnerOverlay.show(view)

            fun current() = token == generation && view != null && isAdded

            fun login() {
                loading = false
                RefreshSpinnerOverlay.hide(view)
                adapter.submitList(emptyList())
                paging.failed("按确定键登录，查看正在直播的 UP 主") {
                    (activity as? MainActivity)?.openSignIn(returnToLive = true)
                }
            }

            fun fail(reason: String = "直播加载失败") {
                if (!current()) return
                loading = false
                RefreshSpinnerOverlay.hide(view)
                paging.failed("$reason，按确定键重试") { loadRooms(append) }
            }

            fun finish(rooms: List<LiveRoomItem>, more: Boolean, after: Int = page + 1) {
                if (!current()) return
                loading = false
                nextPage = after
                val cards = rooms.filterNotNull().filter { it.roomid > 0 && seen.add(it.roomid) }.map(MediaCardMapper::fromLiveRoom)
                adapter.submitList(cards, append)
                RefreshSpinnerOverlay.hide(view)
                paging.completed(more && cards.isNotEmpty(), if (following) "关注的 UP 主暂未开播" else "暂无直播")
            }

            if (following) {
                if (owner <= 0L) return login()
                viewLifecycleOwner.lifecycleScope.launch {
                    var cursor = page
                    while (current()) {
                        val result = api.followingLive(cursor)
                        if (!current()) return@launch
                        if (client !== networkManager.httpClient || appState.userMid != owner) {
                            loading = false
                            adapter.submitList(emptyList())
                            refresh()
                            return@launch
                        }
                        if (result.needsLogin) return@launch login()
                        if (result.error != null) return@launch fail(result.error)
                        // A page of followed accounts may contain only offline hosts.
                        val more = result.hasMoreLiveRooms(seen)
                        if (result.rooms.any { it.roomid !in seen } || !more) {
                            finish(result.rooms, more, cursor + 1)
                            break
                        }
                        nextPage = cursor + 1
                        if (!isResumed || !FollowingLive.canAutoAdvance(page, cursor)) {
                            loading = false
                            RefreshSpinnerOverlay.hide(view)
                            if (append) {
                                paging.completed(more = true)
                            } else {
                                adapter.submitList(emptyList())
                                paging.failed("暂未找到开播的 UP 主，按确定键继续查看") { loadRooms(false) }
                            }
                            break
                        }
                        cursor = nextPage
                    }
                }
                return
            }

            fun fallback() {
                if (!current()) return
                if (append || parentAreaId != 0L) return fail()
                networkManager.getLiveList(object : NetResultCallback<BaseResponse<LiveListWrapper>> {
                    override fun onResponse(response: BaseResponse<LiveListWrapper>?) {
                        val data = response?.takeIf { it.code == 0 }?.data ?: return fail()
                        val rooms = data.recommend_room_list.orEmpty() + data.room_list.orEmpty().flatMap { it?.list.orEmpty() }
                        finish(rooms, false)
                    }
                    override fun onFailure(th: Throwable?) = fail()
                })
            }

            networkManager.getLiveCategoryDetailList(0L, parentAreaId, page,
                object : NetResultCallback<BaseResponse<LiveCategoryDetailListWrapper>> {
                    override fun onResponse(response: BaseResponse<LiveCategoryDetailListWrapper>?) {
                        val data = response?.takeIf { it.code == 0 }?.data ?: return fallback()
                        val rooms = data.list.orEmpty()
                        if (rooms.isEmpty() && !append && parentAreaId == 0L) return fallback()
                        finish(rooms, data.hasNextPage(page))
                    }
                    override fun onFailure(th: Throwable?) = fallback()
                }
            )
        }

        companion object {
            private const val ARG_PARENT_ID = "parent_area_id"
            fun newInstance(parentAreaId: Long): LiveCategoryFeedFragment = LiveCategoryFeedFragment().apply {
                arguments = Bundle().apply { putLong(ARG_PARENT_ID, parentAreaId) }
            }
        }
    }
}
