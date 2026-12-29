package tv.bbll.revive.ui.dialog.profile

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tv.bbll.revive.AppState
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.dialog.DynamicCommentsDialog
import tv.bbll.revive.ui.dialog.TvImageViewer
import tv.bbll.revive.ui.view.GridFocusRecyclerView
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.dp

/**
 * Owns the 动态 (Dynamics) tab inside [tv.bbll.revive.ui.dialog.UserProfileDialog]:
 * offset-based pagination, comments dialog, image viewer, forwarded video play, and like toggle.
 */
class ProfileDynamicsTabController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val networkManager: NetworkManager,
    private val biliExtApi: BiliExtApi,
    private val appState: AppState,
    focusCoordinator: ProfileFocusCoordinator,
    private val targetMid: Long,
    private val displayNameProvider: () -> String,
    private val isHostShowing: () -> Boolean,
    private val isTabActive: () -> Boolean,
    private val onShowLoading: (Boolean) -> Unit,
    private val onHideEmpty: () -> Unit,
    private val onShowEmpty: (String) -> Unit,
    private val onUpdateAdaptiveSize: () -> Unit,
    private val onSelectVideo: (MediaCardItem) -> Unit
) {

    val recyclerView: GridFocusRecyclerView
    val adapter: ProfileDynamicAdapter

    var hasMore: Boolean = true
        private set
    var loadedOnce: Boolean = false
        private set

    private var offset = ""
    private var loading = false

    val itemCount: Int
        get() = adapter.itemCount

    init {
        val dp = context.resources.displayMetrics.density
        val focusColor = ThemePalette.focusHighlightColor(context)
        val activeColor = ThemePalette.activeHighlightColor(context)

        recyclerView = GridFocusRecyclerView(context).apply {
            focusCoordinator.configureRecyclerView(this)
            layoutManager = LinearLayoutManager(context)
            visibility = View.GONE
            clipToPadding = false
            setPadding(0, 0, 0, context.dp(16f))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (dy > 0) maybeLoadMore()
                }
            })
        }
        adapter = ProfileDynamicAdapter(
            dp = dp,
            focusColor = focusColor,
            activeColor = activeColor,
            accentColor = ThemePalette.accentTextColor(context),
            onOpenComments = { entry -> openComments(entry) },
            onPlayVideo = { entry, video -> playDynamicVideo(entry, video) },
            onViewImages = { images, startIdx ->
                TvImageViewer.show(
                    context = context,
                    scope = scope,
                    pictures = images,
                    startIndex = startIdx,
                    userAgent = networkManager.currentUA
                )
            },
            onLongClickDynamic = { entry, pos -> toggleLike(entry, pos) }
        )
        recyclerView.adapter = adapter
    }

    fun onTabSelected() {
        if (!loadedOnce) {
            load(append = false)
        } else if (adapter.itemCount == 0) {
            onShowEmpty("暂无动态")
        }
    }

    fun maybeLoadMore() {
        if (loading || !hasMore) return
        val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
        val last = lm.findLastVisibleItemPosition()
        if (last >= adapter.itemCount - 5 || last == RecyclerView.NO_POSITION) {
            load(append = true)
        }
    }

    fun load(append: Boolean) {
        if (targetMid <= 0L || loading) return
        loading = true
        if (!append && isTabActive()) {
            onShowLoading(true)
            onHideEmpty()
        }
        scope.launch {
            val res = biliExtApi.fetchUserSpaceDynamics(targetMid, if (append) offset else "")
            loading = false
            loadedOnce = true
            if (!isHostShowing()) return@launch
            if (isTabActive()) onShowLoading(false)
            if (!res.ok) {
                if (!append && adapter.itemCount == 0 && isTabActive()) {
                    onShowEmpty(res.errorMessage.ifEmpty { "加载动态失败" })
                }
                return@launch
            }
            hasMore = res.hasMore
            offset = res.nextOffset
            adapter.submit(res.entries, append)
            onUpdateAdaptiveSize()
            if (!append && adapter.itemCount == 0 && isTabActive()) {
                onShowEmpty("暂无动态")
            }
        }
    }

    private fun openComments(entry: BiliExtApi.SpaceDynamicEntry) {
        if (entry.commentId > 0L) {
            DynamicCommentsDialog(
                context = context,
                biliExtApi = biliExtApi,
                oid = entry.commentId,
                replyType = entry.commentType,
                userAgent = networkManager.currentUA
            ).show()
            return
        }
        val dynVideo = entry.video ?: entry.origVideo
        val allImages = (entry.images + entry.origImages).distinct()
        when {
            dynVideo != null -> playDynamicVideo(entry, dynVideo)
            allImages.isNotEmpty() -> TvImageViewer.show(
                context = context,
                scope = scope,
                pictures = allImages,
                startIndex = 0,
                userAgent = networkManager.currentUA
            )
            else -> Toast.makeText(context, "该动态暂不支持查看评论", Toast.LENGTH_SHORT).show()
        }
    }

    private fun playDynamicVideo(entry: BiliExtApi.SpaceDynamicEntry, v: BiliExtApi.SpaceDynamicVideo) {
        val isForwardedVideo = (entry.video == null && entry.origVideo != null)
        val author = if (isForwardedVideo) entry.origAuthorName.ifEmpty { displayNameProvider() } else displayNameProvider()
        onSelectVideo(MediaCardMapper.fromSpaceDynamicVideo(v, author))
    }

    private fun toggleLike(entry: BiliExtApi.SpaceDynamicEntry, pos: Int) {
        if (!appState.isLogin || appState.userMid <= 0L) {
            Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }
        if (entry.id.isEmpty()) return
        val targetLike = !entry.isLiked
        scope.launch {
            val res = biliExtApi.toggleDynamicLike(entry.id, appState.userMid, targetLike)
            if (!isHostShowing()) return@launch
            if (res.ok) {
                entry.isLiked = targetLike
                entry.likeCount = (entry.likeCount + if (targetLike) 1 else -1).coerceAtLeast(0)
                adapter.notifyItemChanged(pos)
                Toast.makeText(context, if (targetLike) "已点赞" else "已取消点赞", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
