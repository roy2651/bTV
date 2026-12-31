package tv.bbll.revive.ui.view

import android.graphics.Color
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.bbll.revive.R
import tv.bbll.revive.util.dp

/** One status view per list, scoped to its pager page. Never append a fake media card. */
internal class GridPaging(private val grid: GridFocusRecyclerView, private val next: () -> Unit) {
    private var browseHint: TextView? = null

    fun useSpaceForShelf(hasShelf: Boolean) {
        val hint = browseHint ?: return
        hint.visibility = if (hasShelf) View.GONE else View.VISIBLE
        val margin = if (hasShelf) 0 else grid.context.dp(43f)
        grid.layoutParams = (grid.layoutParams as FrameLayout.LayoutParams).apply { bottomMargin = margin }
        updateVisibility()
    }

    fun showBrowseHint() {
        val parent = grid.parent as? FrameLayout ?: return
        val height = grid.context.dp(43f)
        grid.layoutParams = (grid.layoutParams as FrameLayout.LayoutParams).apply { bottomMargin = height }
        browseHint = TextView(grid.context).apply {
            gravity = Gravity.CENTER
            text = "﹀  继续向下浏览"
            textSize = 13f
            setTextColor(tv.bbll.revive.util.ThemePalette.textHintColor)
            visibility = View.GONE
            parent.addView(this, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height, Gravity.BOTTOM
            ))
        }
        (status.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.bottomMargin = 0
            status.layoutParams = it
        }
    }

    private var retry: (() -> Unit)? = null
    private var pendingPosition: Int? = null
    private var ready = false
    private var appending = false
    private var initialLoad = false
    private var generation = 0
    private var message = ""
    private val count get() = grid.adapter?.itemCount ?: 0
    private val span get() = (grid.layoutManager as? GridLayoutManager)?.spanCount ?: 1
    private val status = TextView(grid.context).apply {
        id = View.generateViewId()
        visibility = View.GONE
        gravity = Gravity.CENTER
        textSize = 16f
        setTextColor(Color.WHITE)
        setPadding(context.dp(20f), context.dp(10f), context.dp(20f), context.dp(10f))
        setBackgroundResource(R.drawable.tv_page_status)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        setOnFocusChangeListener { _, focused ->
            text = if (!focused && count > 0 && retry != null) "加载失败，向下选择重试" else message
        }
        setOnClickListener {
            val action = retry ?: return@setOnClickListener
            if (count == 0) grid.holdFocusOnSelf() else grid.moveFocusToPosition(grid.lastAdapterPos)
            action()
        }
        setOnKeyListener { _, code, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                (grid.onLeftEdgeEscape ?: return@setOnKeyListener false).invoke()
                true
            } else if (code == KeyEvent.KEYCODE_DPAD_UP) {
                if (count > 0) grid.moveFocusToPosition(grid.lastAdapterPos)
                else (grid.onTopEdgeEscape ?: return@setOnKeyListener false).invoke()
                true
            } else false
        }
    }

    init {
        if (grid.id == View.NO_ID) grid.id = View.generateViewId()
        val parent = grid.parent as ViewGroup
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val bottom = grid.context.dp(8f)
        val params = when (parent) {
            is ConstraintLayout -> ConstraintLayout.LayoutParams(wrap, wrap).apply {
                startToStart = grid.id
                endToEnd = grid.id
                bottomToBottom = grid.id
                bottomMargin = bottom
            }
            else -> FrameLayout.LayoutParams(wrap, wrap, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = bottom
            }
        }
        parent.addView(status, params)
        grid.setPadding(grid.paddingLeft, grid.paddingTop, grid.paddingRight, maxOf(grid.paddingBottom, grid.context.dp(52f)))
        grid.paging = this
        grid.onRequestLoadMore = { if (ready) next() }
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                updateVisibility()
                if (dy > 0 && ready && lastVisible() >= count - span * 2) next()
            }
        })
    }

    private fun lastVisible() = (grid.layoutManager as? LinearLayoutManager)?.findLastVisibleItemPosition() ?: -1

    private fun updateVisibility() {
        val show = message.isNotEmpty() && (count == 0 || appending || lastVisible() >= count - 1 || status.hasFocus())
        status.visibility = if (show) View.VISIBLE else View.GONE
        browseHint?.visibility = if (!show && count > 0 && grid.canScrollVertically(1) &&
            (grid.layoutParams as? FrameLayout.LayoutParams)?.bottomMargin != 0) View.VISIBLE else View.GONE
    }

    private fun show(text: String, action: (() -> Unit)? = null) {
        message = text
        retry = action
        (status.layoutParams as? FrameLayout.LayoutParams)?.let { params ->
            params.gravity = if (count == 0) Gravity.CENTER else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            status.layoutParams = params
        }
        (status.layoutParams as? ConstraintLayout.LayoutParams)?.let { params ->
            params.topToTop = if (count == 0) grid.id else ConstraintLayout.LayoutParams.UNSET
            status.layoutParams = params
        }
        status.text = if (count > 0 && action != null && !status.isFocused) "加载失败，向下选择重试" else text
        status.isFocusable = action != null
        status.isClickable = action != null
        updateVisibility()
        grid.post { updateVisibility() }
    }

    fun loading(append: Boolean) {
        generation++
        ready = false
        initialLoad = !append
        appending = append
        if (!append) pendingPosition = null
        show(if (append) "正在加载更多…" else "")
    }

    fun completed(more: Boolean, empty: String = "暂无内容") {
        // RecyclerView also holds focus briefly while scrolling to an unattached row.
        // An ordinary prefetch completing during that interval must not reset to row 0.
        val entering = initialLoad && grid.isFocused
        initialLoad = false
        appending = false
        ready = more
        show(when {
            count == 0 -> empty
            !more -> "已经到底了"
            else -> ""
        })
        val from = pendingPosition
        pendingPosition = null
        if (count == 0 && entering) grid.onTopEdgeEscape?.invoke()
        if (count > 0 && (from != null || entering)) {
            val token = generation
            grid.post {
                if (token != generation || !grid.hasFocus() || count == 0) return@post
                if (from != null && stillAt(from) && from / span < (count - 1) / span) {
                    grid.moveFocusToPosition((from + span).coerceAtMost(count - 1))
                } else if (entering && grid.isFocused) grid.moveFocusToPosition(0)
            }
        }
    }

    private fun stillAt(position: Int): Boolean {
        val child = grid.focusedChild
        return if (child != null) grid.getChildAdapterPosition(child) == position
        else grid.isFocused && grid.lastAdapterPos == position
    }

    fun failed(text: String = "加载失败，按确定键重试", action: () -> Unit) {
        initialLoad = false
        ready = false
        appending = false
        val wantFocus = grid.hasFocus() && (count == 0 || pendingPosition?.let(::stillAt) == true)
        show(text, action)
        if (wantFocus) status.requestFocus()
        pendingPosition = null
    }

    fun enter(): Boolean {
        if (count == 0 && retry != null) return status.requestFocus()
        if (count == 0) {
            if (!initialLoad && grid.onTopEdgeEscape != null) {
                grid.onTopEdgeEscape?.invoke()
                return true
            }
            grid.holdFocusOnSelf()
            return grid.isFocused
        }
        val first = (grid.layoutManager as? LinearLayoutManager)?.findFirstVisibleItemPosition() ?: 0
        val target = grid.lastAdapterPos.takeIf { it in first..lastVisible() } ?: first
        grid.moveFocusToPosition(target.coerceAtLeast(0))
        return true
    }

    fun bottomTarget(position: Int): View? {
        grid.lastAdapterPos = position
        if (retry != null) {
            status.visibility = View.VISIBLE
            return status
        } else if (ready || appending) {
            pendingPosition = position
            if (ready) next()
        }
        return null
    }
}
