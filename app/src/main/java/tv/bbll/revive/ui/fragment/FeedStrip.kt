package tv.bbll.revive.ui.fragment

import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.ui.view.GridFocusRecyclerView
import tv.bbll.revive.util.dp

/** Small horizontal row above a grid. Never steal focus from a card during history sync. */
internal class FeedStrip(private val grid: GridFocusRecyclerView, private val up: () -> Unit) {
    private val ctx = grid.context
    private val row = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
    private val scroll = HorizontalScrollView(ctx).apply {
        isHorizontalScrollBarEnabled = false
        isFocusable = false
        addView(row)
        isVisible = false
    }
    private val height = ctx.dp(48f)
    init {
        (grid.parent as FrameLayout).addView(scroll, FrameLayout.LayoutParams(-1, height))
        grid.onTopEdgeEscape = {
            if (!scroll.isVisible || !scroll.requestFocus(View.FOCUS_DOWN)) up()
        }
    }

    fun show(title: String, actions: List<Pair<String, () -> Unit>>, selected: Int = -1,
             longPress: ((Int) -> Unit)? = null) {
        val index = row.indexOfChild(row.focusedChild)
        val old = (0 until row.childCount).mapNotNull { row.getChildAt(it) as? TextView }.filter { it.isClickable }
        row.removeAllViews()
        scroll.isVisible = actions.isNotEmpty()
        val params = grid.layoutParams as FrameLayout.LayoutParams
        params.topMargin = if (scroll.isVisible) height else 0
        grid.layoutParams = params
        if (title.isNotEmpty()) row.addView(TextView(ctx).apply {
            text = title
            textSize = 15f
            setTextColor(Color.LTGRAY)
            setPadding(ctx.dp(8f), 0, ctx.dp(12f), 0)
        })
        actions.forEachIndexed { i, (label, action) ->
            val button = (old.getOrNull(i) ?: TvDialogs.makeActionButton(ctx, label, padHDp = 13f, padVDp = 7f,
                textSp = 14f, onClick = action)).apply {
                text = if (i == selected) "✓  $label" else label
                setOnClickListener { action() }
                setTextColor(Color.WHITE)
                maxWidth = ctx.dp(232f)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                if (i == selected) setTextColor(Color.rgb(211, 199, 255))
                if (longPress != null) setOnLongClickListener { longPress(i); true }
                else { setOnLongClickListener(null); isLongClickable = false }
                setOnKeyListener { _, code, event ->
                    if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_DOWN -> grid.paging?.enter() == true
                        KeyEvent.KEYCODE_DPAD_UP -> { up(); true }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> i == actions.lastIndex
                        else -> false
                    }
                }
            }
            row.addView(button, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ctx.dp(8f) })
        }
        if (index >= 0) {
            if (actions.isEmpty()) up()
            else row.getChildAt(index.coerceAtMost(row.childCount - 1))?.requestFocus()
        }
    }
}
