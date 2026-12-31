package tv.bbll.revive.ui.dialog.profile

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.ui.view.GridFocusRecyclerView
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.dp

/**
 * Owns the 合集与系列 (Collections & Series) two-level master/detail tab inside
 * [tv.bbll.revive.ui.dialog.UserProfileDialog].
 */
class ProfileCollectionsTabController(
    context: Context,
    private val scope: CoroutineScope,
    private val biliExtApi: BiliExtApi,
    focusCoordinator: ProfileFocusCoordinator,
    private val targetMid: Long,
    private val displayNameProvider: () -> String,
    private val isHostShowing: () -> Boolean,
    private val isTabActive: () -> Boolean,
    private val onShowLoading: (Boolean) -> Unit,
    private val onHideEmpty: () -> Unit,
    private val onShowEmpty: (String) -> Unit,
    private val onUpdateAdaptiveSize: () -> Unit,
    private val onFallbackFocusTab: () -> Unit,
    private val onSelectVideo: (MediaCardItem) -> Unit
) {

    val container: LinearLayout
    val backButton: TextView
    private val backRow: LinearLayout
    private val detailTitleTv: TextView
    private val collectionsRecycler: GridFocusRecyclerView
    private val videosRecycler: GridFocusRecyclerView
    private val collectionsAdapter: ProfileCollectionAdapter
    private val videosAdapter: VideoGridAdapter

    var activeCollection: BiliExtApi.CollectionEntry? = null
        private set
    var loadedOnce: Boolean = false
        private set

    private var collectionsPage = 1
    private var collectionsHasMore = true
    private var collectionsLoading = false
    private var colVideosPage = 1
    private var colVideosHasMore = true
    private var colVideosLoading = false
    private var detailGeneration = 0

    val isInDetail: Boolean
        get() = activeCollection != null

    val activeRecyclerView: GridFocusRecyclerView
        get() = if (activeCollection != null) videosRecycler else collectionsRecycler

    val activeItemCountAndHasMore: Pair<Int, Boolean>
        get() = if (activeCollection != null) {
            videosAdapter.itemCount to colVideosHasMore
        } else {
            collectionsAdapter.itemCount to collectionsHasMore
        }

    val collectionsCount: Int
        get() = collectionsAdapter.itemCount

    init {
        val dp = context.resources.displayMetrics.density
        val focusColor = ThemePalette.focusHighlightColor(context)
        val activeColor = ThemePalette.activeHighlightColor(context)

        container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        backRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(10f) }
        }
        backButton = TvDialogs.makeActionButton(
            context = context,
            label = "← 返回合集与系列",
            normalColor = ThemePalette.surfaceCardFocusedColor,
            focusColor = focusColor,
            padHDp = 14f,
            padVDp = 6f,
            textSp = 13f
        ) {
            exitDetail()
        }
        detailTitleTv = TextView(context).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = context.dp(12f)
            }
        }
        backRow.addView(backButton)
        backRow.addView(detailTitleTv)
        container.addView(backRow)

        collectionsRecycler = GridFocusRecyclerView(context).apply {
            focusCoordinator.configureRecyclerView(this)
            val grid = GridLayoutManager(context, 2)
            layoutManager = grid
            clipToPadding = false
            setPadding(0, 0, 0, context.dp(16f))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (dy > 0) maybeLoadMoreCollections()
                }
            })
        }
        collectionsAdapter = ProfileCollectionAdapter(dp, focusColor, activeColor) { entry ->
            openDetail(entry)
        }
        collectionsRecycler.adapter = collectionsAdapter
        container.addView(collectionsRecycler)

        videosRecycler = GridFocusRecyclerView(context).apply {
            focusCoordinator.configureRecyclerView(this)
            val grid = GridLayoutManager(context, 3)
            layoutManager = grid
            visibility = View.GONE
            clipToPadding = false
            setPadding(0, 0, 0, context.dp(16f))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (dy > 0) maybeLoadMoreCollectionVideos()
                }
            })
        }
        videosAdapter = VideoGridAdapter { item -> onSelectVideo(item) }
        videosRecycler.adapter = videosAdapter
        container.addView(videosRecycler)
    }

    fun onTabSelected() {
        val detail = activeCollection
        if (detail != null) {
            if (colVideosLoading) onShowLoading(true)
            else if (videosAdapter.itemCount == 0) loadCollectionVideos(detail, append = false)
            return
        }
        if (!loadedOnce) {
            loadCollections(append = false)
        } else if (activeCollection == null && collectionsAdapter.itemCount == 0) {
            onShowEmpty("暂无合集与系列")
        }
    }

    fun maybeLoadMore() {
        if (activeCollection != null) {
            maybeLoadMoreCollectionVideos()
        } else {
            maybeLoadMoreCollections()
        }
    }

    fun handleBackKey(): Boolean {
        if (activeCollection == null) return false
        exitDetail()
        return true
    }

    private fun maybeLoadMoreCollections() {
        if (!loadedOnce || collectionsLoading || !collectionsHasMore) return
        val grid = collectionsRecycler.layoutManager as? GridLayoutManager ?: return
        val last = grid.findLastVisibleItemPosition()
        if (last >= collectionsAdapter.itemCount - 4 || last == RecyclerView.NO_POSITION) {
            loadCollections(append = true)
        }
    }

    private fun maybeLoadMoreCollectionVideos() {
        val col = activeCollection ?: return
        if (colVideosLoading || !colVideosHasMore) return
        val grid = videosRecycler.layoutManager as? GridLayoutManager ?: return
        val last = grid.findLastVisibleItemPosition()
        if (last >= videosAdapter.itemCount - 9 || last == RecyclerView.NO_POSITION) {
            loadCollectionVideos(col, append = true)
        }
    }

    private fun loadCollections(append: Boolean) {
        if (targetMid <= 0L || collectionsLoading) return
        collectionsLoading = true
        if (!append && isTabActive() && activeCollection == null) {
            onShowLoading(true)
            onHideEmpty()
        }
        scope.launch {
            val page = if (append) collectionsPage + 1 else 1
            val res = biliExtApi.fetchUserSeasonsAndSeries(targetMid, page, 20)
            collectionsLoading = false
            if (!isHostShowing()) return@launch
            if (isTabActive() && activeCollection == null) onShowLoading(false)
            if (!res.ok) {
                if (!append && collectionsAdapter.itemCount == 0 && isTabActive()) {
                    onShowEmpty(res.errorMessage.ifEmpty { "加载合集与系列失败" })
                }
                return@launch
            }
            loadedOnce = true
            collectionsPage = page
            collectionsHasMore = res.hasMore
            collectionsAdapter.submit(res.entries, append)
            onUpdateAdaptiveSize()
            if (!append && collectionsAdapter.itemCount == 0 && isTabActive()) {
                onShowEmpty("暂无合集与系列")
            }
        }
    }

    private fun openDetail(col: BiliExtApi.CollectionEntry) {
        detailGeneration++
        activeCollection = col
        colVideosLoading = false
        colVideosPage = 1
        colVideosHasMore = true
        detailTitleTv.text = "${if (col.isSeason) "合集" else "系列"} · ${col.title} (${col.total})"
        backRow.visibility = View.VISIBLE
        collectionsRecycler.visibility = View.GONE
        videosRecycler.visibility = View.VISIBLE
        videosRecycler.lastAdapterPos = 0
        videosAdapter.submitList(emptyList(), false)
        backButton.requestFocus()
        onUpdateAdaptiveSize()
        loadCollectionVideos(col, append = false)
    }

    private fun exitDetail() {
        val previous = activeCollection ?: return
        val index = collectionsAdapter.positionOf(previous).coerceAtLeast(0)
        detailGeneration++
        colVideosLoading = false
        activeCollection = null
        backRow.visibility = View.GONE
        videosRecycler.visibility = View.GONE
        collectionsRecycler.visibility = View.VISIBLE
        onHideEmpty()
        onShowLoading(false)
        onUpdateAdaptiveSize()
        collectionsRecycler.scrollToPosition(index)
        collectionsRecycler.post {
            if (isHostShowing() && isTabActive() && activeCollection == null) {
                collectionsRecycler.findViewHolderForAdapterPosition(index)?.itemView?.requestFocus()
                    ?: onFallbackFocusTab()
            }
        }
    }

    private fun loadCollectionVideos(col: BiliExtApi.CollectionEntry, append: Boolean) {
        if (colVideosLoading) return
        val generation = detailGeneration
        colVideosLoading = true
        if (!append) {
            onShowLoading(true)
            onHideEmpty()
        }
        scope.launch {
            val page = if (append) colVideosPage + 1 else 1
            val res = biliExtApi.fetchCollectionVideos(targetMid, col.id, col.isSeason, page, 20)
            if (!isHostShowing() || detailGeneration != generation || activeCollection !== col) return@launch
            colVideosLoading = false
            if (isTabActive()) onShowLoading(false)
            if (!res.ok) {
                if (isTabActive() && !append && videosAdapter.itemCount == 0) {
                    onShowEmpty(res.errorMessage.ifEmpty { "加载合集视频失败" })
                }
                return@launch
            }
            colVideosPage = page
            colVideosHasMore = res.hasMore
            val cards = res.entries.map { MediaCardMapper.fromCollectionVideo(it, displayNameProvider()) }
            videosAdapter.submitList(cards, append)
            if (!isTabActive()) return@launch
            if (!append && videosAdapter.itemCount == 0) {
                onShowEmpty("该合集暂无视频")
            } else if (!append) {
                videosRecycler.post {
                    if (!isTabActive() || generation != detailGeneration || !backButton.hasFocus()) return@post
                    videosRecycler.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                        ?: backButton.requestFocus()
                }
            }
        }
    }
}
