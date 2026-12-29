package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import tv.bbll.revive.R
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.ui.dialog.profile.FollowersAdapter
import tv.bbll.revive.util.ThemePalette

/**
 * TV-friendly modal dialog displaying the signed-in user's followers list with
 * D-pad navigation, incremental pagination, and click-to-open UP space.
 */
class FollowersDialog(
    context: Context,
    private val biliExtApi: BiliExtApi,
    private val userMid: Long,
    private val onSelectFollower: (BiliExtApi.FollowerEntry) -> Unit
) : Dialog(context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val levelSemaphore = Semaphore(4)
    private val fetchedLevelMids = hashSetOf<Long>()

    private lateinit var titleTv: TextView
    private lateinit var statusTv: TextView
    private lateinit var emptyOrErrorTv: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var recyclerView: RecyclerView
    private lateinit var retryBtn: TextView
    private lateinit var closeBtn: TextView
    private lateinit var adapter: FollowersAdapter

    private var currentPage = 1
    private var totalCount = 0
    private var hasMore = true
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val dm = context.resources.displayMetrics
        val dp = dm.density
        val focusColor = ThemePalette.focusHighlightColor(context)
        val activeColor = ThemePalette.activeHighlightColor(context)

        val root = TvDialogs.createPanel(
            context = context,
            cornerRadiusDp = 16f,
            padHDp = 28f,
            padVDp = 22f
        )

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (14f * dp).toInt())
        }
        titleTv = TextView(context).apply {
            text = context.getString(R.string.my_follower)
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val hintTv = TextView(context).apply {
            text = "点击粉丝查看其 UP 主卡片"
            textSize = 13f
            setTextColor(Color.parseColor("#88AABBCC"))
        }
        headerRow.addView(titleTv)
        headerRow.addView(hintTv)
        root.addView(headerRow)

        val contentHeight = (dm.heightPixels * 0.56f).toInt().coerceAtLeast((300f * dp).toInt())
        val contentArea = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                contentHeight
            )
        }

        recyclerView = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            clipToPadding = false
            setPadding(0, 0, 0, (8f * dp).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        adapter = FollowersAdapter(
            recyclerView = recyclerView,
            dp = dp,
            focusColor = focusColor,
            activeColor = activeColor,
            onNearEnd = { loadNextPageIfNeeded() },
            onClick = { entry ->
                dismiss()
                onSelectFollower(entry)
            }
        )
        recyclerView.adapter = adapter
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0) {
                    val lm = rv.layoutManager as? LinearLayoutManager ?: return
                    val last = lm.findLastVisibleItemPosition()
                    if (last >= adapter.itemCount - 5) {
                        loadNextPageIfNeeded()
                    }
                }
            }
        })
        contentArea.addView(recyclerView)

        progressBar = ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(ThemePalette.spinnerTintColor(context))
            layoutParams = FrameLayout.LayoutParams(
                (44f * dp).toInt(),
                (44f * dp).toInt(),
                Gravity.CENTER
            )
        }
        contentArea.addView(progressBar)

        emptyOrErrorTv = TextView(context).apply {
            textSize = 16f
            setTextColor(Color.parseColor("#AAB2C0"))
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        contentArea.addView(emptyOrErrorTv)
        root.addView(contentArea)

        val footerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (14f * dp).toInt()
            }
        }
        statusTv = TextView(context).apply {
            text = "正在加载粉丝列表..."
            textSize = 13f
            setTextColor(Color.parseColor("#88AABBCC"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        retryBtn = TvDialogs.makeActionButton(
            context = context,
            label = "重试",
            normalColor = Color.parseColor("#FF3A3F4B"),
            focusColor = focusColor,
            padHDp = 22f,
            padVDp = 10f,
            textSp = 15f
        ) {
            loadPage(page = 1, append = false)
        }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (12f * dp).toInt() }
        }
        closeBtn = TvDialogs.makeActionButton(
            context = context,
            label = "关闭",
            normalColor = Color.parseColor("#2AFFFFFF"),
            focusColor = focusColor,
            padHDp = 26f,
            padVDp = 10f,
            textSp = 15f
        ) {
            dismiss()
        }.apply {
            setTypeface(null, Typeface.BOLD)
            isFocusableInTouchMode = true
        }
        footerRow.addView(statusTv)
        footerRow.addView(retryBtn)
        footerRow.addView(closeBtn)
        root.addView(footerRow)

        setContentView(root)
        closeBtn.requestFocus()
        loadPage(page = 1, append = false)
    }

    override fun onStart() {
        super.onStart()
        val dm = context.resources.displayMetrics
        val targetW = (dm.widthPixels * 0.58f).toInt()
            .coerceAtLeast((540f * dm.density).toInt())
        window?.setLayout(targetW, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    override fun onStop() {
        scope.cancel()
        super.onStop()
    }

    private fun loadNextPageIfNeeded() {
        if (loading || !hasMore) return
        loadPage(page = currentPage + 1, append = true)
    }

    private fun loadPage(page: Int, append: Boolean) {
        if (loading) return
        loading = true
        if (!append) {
            progressBar.visibility = View.VISIBLE
            emptyOrErrorTv.visibility = View.GONE
            retryBtn.visibility = View.GONE
            statusTv.text = "正在加载粉丝列表..."
        } else {
            statusTv.text = "正在加载更多..."
        }

        scope.launch {
            val result = biliExtApi.fetchFollowers(vmid = userMid, page = page, pageSize = PAGE_SIZE)
            loading = false
            if (!isShowing) return@launch
            progressBar.visibility = View.GONE

            if (!result.ok) {
                if (!append && adapter.itemCount == 0) {
                    emptyOrErrorTv.text = result.errorMessage.ifEmpty { "粉丝列表加载失败" }
                    emptyOrErrorTv.visibility = View.VISIBLE
                    retryBtn.visibility = View.VISIBLE
                    statusTv.text = ""
                    retryBtn.requestFocus()
                } else {
                    statusTv.text = result.errorMessage.ifEmpty { "加载更多失败" }
                }
                return@launch
            }

            currentPage = page
            if (result.total > 0) {
                totalCount = result.total
                titleTv.text = "${context.getString(R.string.my_follower)} ($totalCount)"
            }
            hasMore = result.hasMore
            adapter.submit(result.entries, append)
            enqueueLevelFetches(result.entries)

            if (adapter.itemCount == 0) {
                emptyOrErrorTv.text = "暂无粉丝"
                emptyOrErrorTv.visibility = View.VISIBLE
                statusTv.text = ""
                closeBtn.requestFocus()
            } else {
                emptyOrErrorTv.visibility = View.GONE
                val loaded = adapter.itemCount
                statusTv.text = when {
                    totalCount > 0 && hasMore -> "已加载 $loaded / $totalCount · 向下翻页加载更多"
                    totalCount > 0 -> "已显示全部 $loaded / $totalCount 位粉丝"
                    hasMore -> "已加载 $loaded 位粉丝 · 向下翻页加载更多"
                    else -> "已显示 $loaded 位粉丝"
                }
                if (!append) {
                    recyclerView.post {
                        recyclerView.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                            ?: recyclerView.getChildAt(0)?.requestFocus()
                    }
                }
            }
        }
    }

    private fun enqueueLevelFetches(entries: List<BiliExtApi.FollowerEntry>) {
        entries.forEach { entry ->
            if (entry.level >= 0 || !fetchedLevelMids.add(entry.mid)) return@forEach
            scope.launch {
                val lv = levelSemaphore.withPermit {
                    biliExtApi.fetchUserLevel(entry.mid)
                }
                if (lv >= 0 && isShowing) {
                    adapter.updateLevel(entry.mid, lv)
                }
            }
        }
    }

    companion object {
        private const val PAGE_SIZE = 20
    }
}
