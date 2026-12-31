package tv.bbll.revive.ui.fragment

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.core.text.HtmlCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import tv.bbll.revive.R
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.data.prefs.SearchHistoryStore
import tv.bbll.revive.model.search.SearchType
import tv.bbll.revive.network.ShareTarget
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.LanSearchServer
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.HotWordWrapper
import tv.bbll.revive.network.response.SearchResponseWrapper
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.SearchPillAdapter
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.view.GridFocusRecyclerView
import tv.bbll.revive.ui.view.GridPaging
import tv.bbll.revive.ui.view.keyboard.KeyboardView

class SearchFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val pgcLauncher by lazy { PgcEpisodeLauncher(this, networkManager) }
    private val extApi: BiliExtApi by inject()
    private val appPrefs: AppPreferences by inject()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var suggestJob: Job? = null

    private lateinit var editText: EditText
    private lateinit var keyboardView: KeyboardView
    private lateinit var centerRecyclerView: RecyclerView
    private lateinit var hotRecyclerView: RecyclerView
    private lateinit var resultContainer: ViewGroup
    private lateinit var resultTabLayout: TabLayout
    private lateinit var orderButton: View
    private lateinit var orderText: TextView
    private lateinit var resultRecyclerView: GridFocusRecyclerView
    private lateinit var paging: GridPaging
    private lateinit var resultAdapter: VideoGridAdapter
    private lateinit var emptyResults: TextView
    private lateinit var centerAdapter: SearchPillAdapter
    private lateinit var hotAdapter: SearchPillAdapter

    private var lanSearchServer: LanSearchServer? = null
    private val hotKeywords = mutableListOf<String>()
    private val hotDisplayToQuery = mutableMapOf<String, String>()
    private val searchHistory = mutableListOf<String>()

    private var currentKeyword: String = ""
    private var currentSearchType: SearchType = SearchType.Video
    private var directJob: Job? = null
    private var duration = 0
    private var zone = 0
    private var days = 0
    private var currentOrderIndex: Int = 0
    private val searchOrders = listOf(
        "totalrank" to "综合排序",
        "click" to "最多点击",
        "pubdate" to "最新发布",
        "dm" to "最多弹幕",
        "stow" to "最多收藏"
    )
    private val pagination = PageRequests()
    private var pendingSuggestRunnable: Runnable? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_search_new, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        editText = view.findViewById(R.id.edit_text)
        keyboardView = view.findViewById(R.id.view_keyboard)
        centerRecyclerView = view.findViewById(R.id.recycler_view_center)
        hotRecyclerView = view.findViewById(R.id.recycler_view_end)
        resultContainer = view.findViewById(R.id.view_search_result)

        centerRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        hotRecyclerView.layoutManager = LinearLayoutManager(requireContext())

        loadHistoryFromPrefs()

        centerAdapter = SearchPillAdapter(
            prefix = "🕒 ",
            onClick = { keyword ->
                editText.setText(keyword)
                editText.setSelection(keyword.length)
                performSearch(keyword, append = false)
            },
            onLongClick = { keyword ->
                if (editText.text.toString().trim().isEmpty()) {
                    removeHistoryItem(keyword)
                    Toast.makeText(requireContext(), "已删除搜索记录：$keyword", Toast.LENGTH_SHORT).show()
                    true
                } else false
            }
        )
        centerRecyclerView.adapter = centerAdapter

        hotAdapter = SearchPillAdapter(
            prefix = "🔥 ",
            onClick = { display ->
                val actualKeyword = hotDisplayToQuery[display] ?: display
                editText.setText(actualKeyword)
                editText.setSelection(actualKeyword.length)
                performSearch(actualKeyword, append = false)
            }
        )
        hotRecyclerView.adapter = hotAdapter

        // Bind original TabLayout (视频/番剧/影视/直播/用户) & sort button inside view_search_result
        resultTabLayout = resultContainer.findViewById(R.id.tab_search_result)
        orderButton = resultContainer.findViewById(R.id.button_order)
        orderText = resultContainer.findViewById(R.id.text_order)

        val searchTabs = listOf(
            "视频" to SearchType.Video,
            "番剧" to SearchType.Animation,
            "影视" to SearchType.FilmAndTv,
            "直播" to SearchType.LiveRoom,
            "用户" to SearchType.User
        )
        resultTabLayout.removeAllTabs()
        searchTabs.forEach { (title, _) ->
            resultTabLayout.addTab(resultTabLayout.newTab().setText(title))
        }
        resultTabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val (_, type) = searchTabs.getOrElse(tab.position) { searchTabs.first() }
                if (currentSearchType != type) {
                    currentSearchType = type
                    orderButton.visibility = if (type == SearchType.Video) View.VISIBLE else View.GONE
                    if (currentKeyword.isNotEmpty() && resultContainer.visibility == View.VISIBLE) {
                        performSearch(currentKeyword, append = false)
                    }
                }
            }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {
                if (currentKeyword.isNotEmpty() && resultContainer.visibility == View.VISIBLE) {
                    performSearch(currentKeyword, append = false)
                }
            }
        })

        orderText.text = "排序筛选"
        orderButton.setOnClickListener { filters() }

        val dp = resources.displayMetrics.density
        val grid = GridLayoutManager(requireContext(), 4)
        resultRecyclerView = GridFocusRecyclerView(requireContext()).apply {
            layoutManager = grid
            setHasFixedSize(true)
            setItemViewCacheSize(16)
            layoutParams = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(
                0,
                0
            ).apply {
                topToBottom = R.id.tab_search_result
                bottomToBottom = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                endToEnd = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
            }
            setPadding((16f * dp).toInt(), (8f * dp).toInt(), (16f * dp).toInt(), (28f * dp).toInt())
            clipToPadding = false
        }
        resultAdapter = VideoGridAdapter(onLongClick = { videoActions(it) }) { item -> openMediaCard(item, pgcLauncher) }
        resultRecyclerView.adapter = resultAdapter
        resultContainer.addView(resultRecyclerView)
        paging = GridPaging(resultRecyclerView) { performSearch(currentKeyword, append = true) }
        emptyResults = TextView(requireContext()).apply {
            visibility = View.GONE
            textSize = 18f
            gravity = android.view.Gravity.CENTER
            layoutParams = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(0, 0).apply {
                topToBottom = R.id.tab_search_result
                bottomToBottom = 0
                startToStart = 0
                endToEnd = 0
            }
        }
        resultContainer.addView(emptyResults)

        editText.isFocusable = true
        editText.isFocusableInTouchMode = true
        editText.setOnClickListener {
            if (resultContainer.visibility == View.VISIBLE) {
                showKeyboardMode()
            }
            showSystemKeyboard()
        }

        // Wire KeyboardView actions
        keyboardView.onKeyInput = { ch ->
            editText.append(ch)
        }
        keyboardView.onBackspace = {
            val s = editText.text.toString()
            if (s.isNotEmpty()) {
                editText.setText(s.dropLast(1))
                editText.setSelection(editText.text.length)
            }
        }
        keyboardView.onClear = {
            editText.setText("")
            showKeyboardMode()
        }
        keyboardView.onSearch = {
            val q = editText.text.toString().trim()
            if (q.isNotEmpty()) {
                performSearch(q, append = false)
            } else {
                Toast.makeText(requireContext(), "请输入搜索关键词", Toast.LENGTH_SHORT).show()
            }
        }
        keyboardView.onRequestPhoneQrUrl = {
            startLanServer()
        }

        // Instant pinyin-initial & keyword search suggestions when typing; search history when empty
        editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                directJob?.cancel()
                pgcLauncher.cancelPending()
                val term = s?.toString()?.trim().orEmpty()
                pendingSuggestRunnable?.let { mainHandler.removeCallbacks(it) }
                if (ShareTarget.hasLink(term)) return
                if (term.isEmpty()) {
                    showHistoryInCenter()
                    return
                }
                val task = Runnable { fetchSearchSuggestions(term) }
                pendingSuggestRunnable = task
                mainHandler.postDelayed(task, 180L)
            }
        })

        editText.setOnEditorActionListener { _, actionId, event ->
            val isSearchAction = actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_GO ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            if (isSearchAction) {
                val q = editText.text.toString().trim()
                if (q.isNotEmpty()) {
                    hideSystemKeyboard()
                    performSearch(q, append = false)
                }
                true
            } else false
        }

        showHistoryInCenter()
        ensureBuvidCookie()
        loadHotWords()

        val initialQuery = arguments?.getString(ARG_INITIAL_QUERY)?.trim().orEmpty()
        if (initialQuery.isNotEmpty()) {
            editText.setText(initialQuery)
            editText.setSelection(initialQuery.length)
            performSearch(initialQuery, append = false)
        }
    }

    private fun showSystemKeyboard() {
        editText.requestFocus()
        editText.setSelection(editText.text?.length ?: 0)
        editText.post {
            val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return@post
            imm.restartInput(editText)
            @Suppress("DEPRECATION")
            imm.showSoftInput(editText, InputMethodManager.SHOW_FORCED)
        }
    }

    private fun hideSystemKeyboard() {
        val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.hideSoftInputFromWindow(editText.windowToken, 0)
    }

    private fun startLanServer(): String? {
        val ctx = context ?: return null
        if (lanSearchServer == null) {
            lanSearchServer = LanSearchServer(
                context = ctx.applicationContext,
                getHotWords = { hotKeywords.toList() },
                getHistory = { searchHistory.toList() },
                onSearchSubmit = { kw ->
                    if (view == null || !isResumed || parentFragmentManager.backStackEntryCount > 0) return@LanSearchServer
                    editText.setText(kw)
                    editText.setSelection(editText.length())
                    performSearch(kw, append = false)
                },
                onHistoryDelete = { kw ->
                    if (!isAdded) return@LanSearchServer
                    removeHistoryItem(kw)
                },
                onHistoryClear = {
                    if (!isAdded) return@LanSearchServer
                    searchHistory.clear()
                    saveHistoryToPrefs()
                    if (editText.text.toString().trim().isEmpty()) {
                        showHistoryInCenter()
                    }
                }
            )
        }
        val url = lanSearchServer?.start()
        if (url == null) {
            Toast.makeText(ctx, "启动手机输入服务失败，请检查网络连接", Toast.LENGTH_SHORT).show()
        }
        return url
    }

    private fun showKeyboardMode() {
        pagination.reset()
        pgcLauncher.cancelPending()
        resultContainer.visibility = View.GONE
        keyboardView.visibility = View.VISIBLE
        hotRecyclerView.visibility = View.VISIBLE
        if (editText.text.toString().trim().isEmpty()) {
            showHistoryInCenter()
        } else if (centerAdapter.itemCount > 0) {
            centerRecyclerView.visibility = View.VISIBLE
        }
        keyboardView.requestFocus()
    }

    private fun loadHistoryFromPrefs() {
        searchHistory.clear()
        searchHistory.addAll(SearchHistoryStore.parse(appPrefs.searchHistoryJson))
    }

    private fun saveHistoryToPrefs() {
        appPrefs.searchHistoryJson = SearchHistoryStore.serialize(searchHistory)
    }

    private fun addHistoryItem(keyword: String) {
        if (SearchHistoryStore.record(searchHistory, keyword)) {
            saveHistoryToPrefs()
        }
    }

    private fun removeHistoryItem(keyword: String) {
        val removedIdx = searchHistory.indexOf(keyword)
        searchHistory.remove(keyword)
        saveHistoryToPrefs()
        if (editText.text.toString().trim().isEmpty() && resultContainer.visibility != View.VISIBLE) {
            showHistoryInCenter()
            if (searchHistory.isNotEmpty()) {
                val targetIdx = removedIdx.coerceIn(0, searchHistory.lastIndex)
                centerRecyclerView.post {
                    centerRecyclerView.findViewHolderForAdapterPosition(targetIdx)?.itemView?.requestFocus()
                        ?: centerRecyclerView.getChildAt(0)?.requestFocus()
                }
            } else {
                keyboardView.post { keyboardView.requestFocus() }
            }
        }
    }

    private fun showHistoryInCenter() {
        if (resultContainer.visibility == View.VISIBLE) {
            centerRecyclerView.visibility = View.GONE
            return
        }
        if (searchHistory.isNotEmpty()) {
            centerAdapter.setPrefix("🕒 ")
            centerAdapter.submitList(searchHistory.toList())
            centerRecyclerView.visibility = View.VISIBLE
        } else {
            centerAdapter.submitList(emptyList())
            centerRecyclerView.visibility = View.GONE
        }
    }

    private fun ensureBuvidCookie() {
        viewLifecycleOwner.lifecycleScope.launch {
            extApi.ensureBuvidCookies()
        }
    }

    private fun fetchSearchSuggestions(term: String) {
        suggestJob?.cancel()
        suggestJob = viewLifecycleOwner.lifecycleScope.launch {
            val suggestions = extApi.fetchSearchSuggestions(term)
            if (!isAdded) return@launch
            if (editText.text.toString().trim() != term) return@launch
            if (suggestions.isNotEmpty() && resultContainer.visibility != View.VISIBLE) {
                centerAdapter.setPrefix("")
                centerAdapter.submitList(suggestions)
                centerRecyclerView.visibility = View.VISIBLE
            } else {
                centerRecyclerView.visibility = View.GONE
            }
        }
    }

    private fun loadHotWords() {
        networkManager.getSearchHotWord(object : NetResultCallback<HotWordWrapper> {
            override fun onResponse(response: HotWordWrapper?) {
                if (!isAdded) return
                hotKeywords.clear()
                hotDisplayToQuery.clear()
                val displays = response?.list.orEmpty().mapNotNull { hw ->
                    val disp = hw.show_name.ifEmpty { hw.keyword }.trim()
                    val kw = hw.keyword.ifEmpty { disp }.trim()
                    if (disp.isEmpty()) null else {
                        hotKeywords.add(disp)
                        hotDisplayToQuery[disp] = kw
                        disp
                    }
                }
                hotAdapter.submitList(displays)
            }

            override fun onFailure(th: Throwable?) {}
        })
    }

    private fun filters() {
        val durations = listOf("不限时长", "10 分钟以内", "10–30 分钟", "30–60 分钟", "60 分钟以上")
        val dates = listOf(0, 1, 7, 30, 90, 365)
        val zones = linkedMapOf(0 to "全部分区", 1 to "动画", 3 to "音乐", 4 to "游戏", 5 to "娱乐", 11 to "电视剧",
            13 to "番剧", 23 to "电影", 36 to "知识", 129 to "舞蹈", 160 to "生活", 181 to "影视", 188 to "科技", 211 to "美食", 234 to "运动")
        fun apply() {
            orderText.text = if (duration + zone + days + currentOrderIndex > 0) "筛选中" else "排序筛选"
            performSearch(currentKeyword, false)
        }
        fun pick(title: String, list: List<String>, index: Int, save: (Int) -> Unit) =
            TvDialogs.showOptionList(requireContext(), title, list, index) { save(it); apply() }
        fun date(value: Int) = if (value == 0) "不限日期" else "近 $value 天"
        actions("排序与筛选", listOf(
            "排序    ${searchOrders[currentOrderIndex].second}" to {
                pick("排序", searchOrders.map { it.second }, currentOrderIndex) { currentOrderIndex = it }
            },
            "时长    ${durations[duration]}" to { pick("视频时长", durations, duration) { duration = it } },
            "发布    ${date(days)}" to { pick("发布日期", dates.map(::date), dates.indexOf(days)) { days = dates[it] } },
            "分区    ${zones[zone]}" to { pick("分区", zones.values.toList(), zones.keys.indexOf(zone)) { zone = zones.keys.elementAt(it) } },
            "清除筛选" to { duration = 0; zone = 0; days = 0; currentOrderIndex = 0; apply() }
        ))
    }

    private fun directSearch(input: String): Boolean {
        directJob?.cancel()
        val target = ShareTarget.parse(input)
        if (target == null) {
            if (!ShareTarget.hasLink(input)) return false
            notice("仅支持哔哩哔哩视频、剧集、直播或个人空间链接")
            return true
        }
        pgcLauncher.cancelPending()
        pagination.reset()
        suggestJob?.cancel()
        val host = activity as? MainActivity ?: return true
        val stack = host.supportFragmentManager.backStackEntryCount
        directJob = viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.withResumed { }
            val resolved = ShareTarget.resolve(target)
            if (!isResumed || host.supportFragmentManager.isStateSaved || stack != host.supportFragmentManager.backStackEntryCount) return@launch
            if (resolved == null) return@launch notice("无法解析分享链接，请输入 BV 或 AV 号")
            val id = resolved.id
            when (resolved.kind) {
                "bv" -> host.openVideoPlayer(id)
                "av" -> host.openVideoPlayer("", id.toLong())
                "uid" -> host.openUpSpace(id, "UID $id")
                "live" -> host.openLivePlayer(id.toLong(), "直播间 $id")
                "ep" -> pgcLauncher.open(0, "", id.toLong())
                "ss" -> pgcLauncher.open(id.toLong(), "")
            }
        }
        return true
    }

    private fun performSearch(keyword: String, append: Boolean) {
        if (!append && directSearch(keyword)) return
        if (keyword.isEmpty()) return
        val request = pagination.begin(append) ?: return
        paging.loading(append)
        if (!append) {
            pgcLauncher.cancelPending()
            currentKeyword = keyword
            resultAdapter.submitList(emptyList())
            emptyResults.visibility = View.GONE
            addHistoryItem(keyword)
            orderButton.visibility = if (currentSearchType == SearchType.Video) View.VISIBLE else View.GONE
        }
        val requestType = currentSearchType
        fun fail(message: String) {
            if (!pagination.fail(request) || view == null) return
            if (append) {
                paging.failed { performSearch(currentKeyword, append = true) }
            } else if (resultContainer.visibility == View.VISIBLE) {
                emptyResults.text = "$message，按确认键重试"
                emptyResults.visibility = View.VISIBLE
                focusResultTab()
            } else {
                Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
            }
        }
        val orderParam = if (requestType == SearchType.Video) searchOrders[currentOrderIndex].first else "totalrank"
        networkManager.searchByTypeWbi(
            requestType,
            keyword,
            request.page,
            orderParam,
            if (requestType == SearchType.Video) duration else 0,
            if (requestType == SearchType.Video) zone else 0,
            if (requestType == SearchType.Video) days else 0,
            object : NetResultCallback<BaseResponse<SearchResponseWrapper>> {
                override fun onResponse(response: BaseResponse<SearchResponseWrapper>?) {
                    val rawList = response?.data?.result.orEmpty()
                    if (response == null) return fail("搜索服务暂不可用")
                    if (response.code != 0) return fail("搜索受限 (${response.code}): ${response.message.orEmpty()}")
                    val data = response.data ?: return fail("没有收到搜索结果")
                    if (data.needsVerification()) return fail("平台要求验证，请先登录或稍后重试")
                    val hasMore = if (data.numPages > 0) request.page < data.numPages else rawList.size >= 15
                    if (!pagination.accept(request, hasMore && rawList.isNotEmpty()) || view == null) return
                    val items = rawList.map { s ->
                        val rawTitle = when (requestType) {
                            SearchType.User -> s.uname.orEmpty().ifEmpty { s.title.orEmpty() }
                            else -> s.title.orEmpty()
                        }
                        val cleanTitle = HtmlCompat.fromHtml(rawTitle, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
                        MediaCardMapper.fromSearchItem(s, requestType, cleanTitle)
                    }
                    if (!append) {
                        keyboardView.visibility = View.GONE
                        centerRecyclerView.visibility = View.GONE
                        hotRecyclerView.visibility = View.GONE
                        resultContainer.visibility = View.VISIBLE
                        resultAdapter.submitList(items, false)
                        if (items.isEmpty()) {
                            emptyResults.text = "未找到相关内容，试试其他关键词或切换分类"
                            emptyResults.visibility = View.VISIBLE
                            focusResultTab()
                        } else {
                            resultRecyclerView.post {
                                resultRecyclerView.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                                    ?: resultRecyclerView.getChildAt(0)?.requestFocus()
                            }
                        }
                    } else if (items.isNotEmpty()) {
                        resultAdapter.submitList(items, true)
                    }
                    paging.completed(hasMore && rawList.isNotEmpty(), empty = "")
                }

                override fun onFailure(th: Throwable?) {
                    fail("搜索失败，请检查网络")
                }
            }
        )
    }

    private fun focusResultTab() {
        val row = resultTabLayout.getChildAt(0) as? ViewGroup
        row?.getChildAt(resultTabLayout.selectedTabPosition)?.requestFocus()
    }

    override fun onDestroyView() {
        pagination.reset()
        super.onDestroyView()
        pendingSuggestRunnable?.let { mainHandler.removeCallbacks(it) }
        lanSearchServer?.stop()
        lanSearchServer = null
    }

    companion object {
        private const val ARG_INITIAL_QUERY = "initial_query"

        fun newInstance(initialQuery: String = ""): SearchFragment =
            SearchFragment().apply {
                if (initialQuery.isNotBlank()) {
                    arguments = Bundle().apply {
                        putString(ARG_INITIAL_QUERY, initialQuery.trim())
                    }
                }
            }
    }
}
