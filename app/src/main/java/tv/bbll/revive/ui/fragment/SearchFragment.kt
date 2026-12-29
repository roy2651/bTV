package tv.bbll.revive.ui.fragment

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import androidx.core.text.HtmlCompat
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
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tv.bbll.revive.R
import tv.bbll.revive.model.search.SearchType
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.LanSearchServer
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.HotWordWrapper
import tv.bbll.revive.network.response.SearchResponseWrapper
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.SearchPillAdapter
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.view.keyboard.KeyboardView
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.data.prefs.SearchHistoryStore
import org.koin.android.ext.android.inject

class SearchFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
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
    private lateinit var resultRecyclerView: RecyclerView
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
    private var currentOrderIndex: Int = 0
    private val searchOrders = listOf(
        "totalrank" to "综合排序",
        "click" to "最多点击",
        "pubdate" to "最新发布",
        "dm" to "最多弹幕",
        "stow" to "最多收藏"
    )
    private var searchPage: Int = 1
    private var searchLoading: Boolean = false
    private var searchHasMore: Boolean = true
    private var searchGeneration: Int = 0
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

        orderText.text = searchOrders[currentOrderIndex].second
        orderButton.setOnClickListener {
            currentOrderIndex = (currentOrderIndex + 1) % searchOrders.size
            orderText.text = searchOrders[currentOrderIndex].second
            if (currentKeyword.isNotEmpty()) {
                performSearch(currentKeyword, append = false)
            }
        }

        val dp = resources.displayMetrics.density
        val grid = GridLayoutManager(requireContext(), 4)
        resultRecyclerView = tv.bbll.revive.ui.view.GridFocusRecyclerView(requireContext()).apply {
            layoutManager = grid
            setHasFixedSize(true)
            setItemViewCacheSize(16)
            onRequestLoadMore = {
                if (!searchLoading && searchHasMore && currentKeyword.isNotEmpty()) {
                    searchPage++
                    performSearch(currentKeyword, append = true)
                }
            }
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
        resultAdapter = VideoGridAdapter { item ->
            val act = activity as? MainActivity ?: return@VideoGridAdapter
            when {
                item.isLive -> act.openLivePlayer(item.roomId, item.title, item.upName, item.bvid)
                currentSearchType == SearchType.User && item.bvid.isNotEmpty() -> act.openUpSpace(item.bvid, item.title)
                else -> act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
            }
        }
        resultRecyclerView.adapter = resultAdapter
        resultRecyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !searchLoading && searchHasMore && currentKeyword.isNotEmpty()) {
                    val last = grid.findLastVisibleItemPosition()
                    if (last >= resultAdapter.itemCount - 8) {
                        searchPage++
                        performSearch(currentKeyword, append = true)
                    }
                }
            }
        })
        resultContainer.addView(resultRecyclerView)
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
                val term = s?.toString()?.trim().orEmpty()
                pendingSuggestRunnable?.let { mainHandler.removeCallbacks(it) }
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
                    if (!isAdded) return@LanSearchServer
                    editText.setText(kw)
                    editText.setSelection(kw.length)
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
        searchGeneration++
        searchLoading = false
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

    private fun performSearch(keyword: String, append: Boolean) {
        if (keyword.isEmpty()) return
        if (!append) {
            searchGeneration++
            currentKeyword = keyword
            searchPage = 1
            searchHasMore = true
            addHistoryItem(keyword)
            orderButton.visibility = if (currentSearchType == SearchType.Video) View.VISIBLE else View.GONE
        }
        if (!append) emptyResults.visibility = View.GONE
        val requestGen = searchGeneration
        val requestType = currentSearchType
        searchLoading = true
        val orderParam = if (requestType == SearchType.Video) searchOrders[currentOrderIndex].first else "totalrank"
        networkManager.searchByTypeWbi(
            requestType,
            keyword,
            searchPage,
            orderParam,
            object : NetResultCallback<BaseResponse<SearchResponseWrapper>> {
                override fun onResponse(response: BaseResponse<SearchResponseWrapper>?) {
                    if (requestGen != searchGeneration || !isAdded) return
                    searchLoading = false
                    val rawList = response?.data?.result.orEmpty()
                    if (response == null) {
                        Toast.makeText(requireContext(), "搜索服务暂不可用，请稍后再试", Toast.LENGTH_SHORT).show()
                        return
                    }
                    if (response.code != 0 && rawList.isEmpty()) {
                        Toast.makeText(
                            requireContext(),
                            "搜索受限 (${response.code}): ${response.message ?: "请稍后重试"}",
                            Toast.LENGTH_SHORT
                        ).show()
                        return
                    }
                    val items = rawList.map { s ->
                        val rawTitle = when (requestType) {
                            SearchType.User -> s.uname.orEmpty().ifEmpty { s.title.orEmpty() }
                            else -> s.title.orEmpty()
                        }
                        val cleanTitle = HtmlCompat.fromHtml(rawTitle, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
                        MediaCardMapper.fromSearchItem(s, requestType, cleanTitle)
                    }
                    searchHasMore = items.size >= 15
                    if (!append) {
                        keyboardView.visibility = View.GONE
                        centerRecyclerView.visibility = View.GONE
                        hotRecyclerView.visibility = View.GONE
                        resultContainer.visibility = View.VISIBLE
                        resultAdapter.submitList(items, false)
                        if (items.isEmpty()) {
                            emptyResults.text = "未找到相关内容，试试其他关键词或切换分类"
                            emptyResults.visibility = View.VISIBLE
                            val row = resultTabLayout.getChildAt(0) as? ViewGroup
                            row?.getChildAt(resultTabLayout.selectedTabPosition)?.requestFocus()
                        } else {
                            resultRecyclerView.post {
                                resultRecyclerView.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                                    ?: resultRecyclerView.getChildAt(0)?.requestFocus()
                            }
                        }
                    } else if (items.isNotEmpty()) {
                        resultAdapter.submitList(items, true)
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (requestGen != searchGeneration || !isAdded) return
                    searchLoading = false
                    Toast.makeText(requireContext(), "搜索失败: ${th?.message ?: "网络异常"}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    override fun onDestroyView() {
        searchGeneration++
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
