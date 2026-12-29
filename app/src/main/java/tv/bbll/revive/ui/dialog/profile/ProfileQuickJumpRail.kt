package tv.bbll.revive.ui.dialog.profile

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.dp
import tv.bbll.revive.util.dpF

/**
 * Right-side quick-jump rail (position counter + Header / Top / Bottom buttons)
 * for [tv.bbll.revive.ui.dialog.UserProfileDialog].
 */
class ProfileQuickJumpRail(
    context: Context,
    topUpTargetId: Int,
    onJumpHeader: () -> Unit,
    onJumpTop: () -> Unit,
    onJumpBottom: () -> Unit
) {

    val rootView: LinearLayout
    val btnJumpHeader: TextView
    val btnJumpTop: TextView
    val btnJumpBottom: TextView
    private val posTv: TextView

    val isVisible: Boolean
        get() = rootView.visibility == View.VISIBLE

    init {
        val focusColor = ThemePalette.focusHighlightColor(context)
        val rail = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                context.dp(68f),
                LinearLayout.LayoutParams.MATCH_PARENT
            ).apply {
                marginStart = context.dp(10f)
            }
        }

        posTv = TextView(context).apply {
            text = ""
            textSize = 11f
            setTextColor(ThemePalette.textMutedColor)
            gravity = Gravity.CENTER
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = context.dp(10f)
            }
        }
        rail.addView(posTv)

        fun makeRailButton(label: String, onClick: () -> Unit): TextView {
            val radius = context.dpF(10f)
            val normalBg = ThemePalette.roundedDrawable(Color.parseColor("#24FFFFFF"), radius)
            val focusedBg = ThemePalette.roundedDrawable(focusColor, radius)
            return TextView(context).apply {
                id = View.generateViewId()
                text = label
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                setPadding(context.dp(4f), context.dp(10f), context.dp(4f), context.dp(10f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = context.dp(10f)
                }
                ThemePalette.bindFocusBackground(this, normalBg, focusedBg)
                setOnClickListener { onClick() }
            }
        }

        btnJumpHeader = makeRailButton("↑ 顶栏", onJumpHeader)
        btnJumpTop = makeRailButton("▲ 顶部", onJumpTop)
        btnJumpBottom = makeRailButton("▼ 底部", onJumpBottom)

        btnJumpHeader.nextFocusUpId = topUpTargetId
        btnJumpHeader.nextFocusDownId = btnJumpTop.id
        btnJumpHeader.nextFocusRightId = btnJumpHeader.id

        btnJumpTop.nextFocusUpId = btnJumpHeader.id
        btnJumpTop.nextFocusDownId = btnJumpBottom.id
        btnJumpTop.nextFocusRightId = btnJumpTop.id

        btnJumpBottom.nextFocusUpId = btnJumpTop.id
        btnJumpBottom.nextFocusDownId = btnJumpBottom.id
        btnJumpBottom.nextFocusRightId = btnJumpBottom.id

        rail.addView(btnJumpHeader)
        rail.addView(btnJumpTop)
        rail.addView(btnJumpBottom)
        rootView = rail
    }

    fun updateTopFocusTarget(targetViewId: Int) {
        btnJumpHeader.nextFocusUpId = targetViewId
    }

    fun update(
        currentAdapterPos: Int,
        count: Int,
        hasMore: Boolean,
        baseOffset: Int = 0,
        totalCount: Int = 0
    ) {
        if (count <= 0) {
            rootView.visibility = View.GONE
            return
        }
        rootView.visibility = View.VISIBLE
        val displayPos = baseOffset + (currentAdapterPos + 1).coerceIn(1, count)
        val displayTotal = maxOf(totalCount, baseOffset + count)
        val suffix = if (hasMore && totalCount <= 0) "+" else ""
        posTv.text = "$displayPos/$displayTotal$suffix"
    }

    fun containsFocus(view: View?): Boolean {
        if (view == null) return false
        var cur = view.parent
        while (cur != null) {
            if (cur === rootView) return true
            cur = cur.parent
        }
        return false
    }
}
