package tv.bbll.revive.ui.player

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import tv.bbll.revive.ui.view.exoplayer.MyPlayerControlView
import tv.bbll.revive.util.FormatUtils
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.VideoStaffHelper
import tv.bbll.revive.util.dp
import tv.bbll.revive.util.dpF

/**
 * Renders the top subtitle row of [MyPlayerControlView]: collaborative UP staff chips or single UP
 * link alongside view count, publish timestamp, and real-time watching count.
 */
object PlayerSubtitleBinder {

    fun bind(
        ctrl: MyPlayerControlView,
        ctx: Context?,
        isLive: Boolean,
        upName: String,
        upMid: String,
        staff: List<VideoStaffHelper.StaffEntry>,
        viewCount: Long,
        pubDateSec: Long,
        watchingTotal: String,
        onOpenUpProfile: (mid: String, name: String, face: String) -> Unit
    ) {
        val hasMultiStaff = !isLive && staff.size > 1 && ctx != null
        if (hasMultiStaff) {
            val safeCtx = ctx!!
            val focusColor = ThemePalette.focusHighlightColor(safeCtx)
            ctrl.textUpName.visibility = View.GONE
            ctrl.textUpName.setOnClickListener(null)
            ctrl.viewVideoStaff.removeAllViews()
            staff.forEachIndexed { idx, member ->
                val radius = safeCtx.dpF(12f)
                val normalBg = ThemePalette.roundedDrawable(ThemePalette.surfaceCardFocusedColor, radius)
                val focusBg = ThemePalette.roundedDrawable(focusColor, radius)
                val chip = TextView(safeCtx).apply {
                    id = View.generateViewId()
                    text = member.chipLabel()
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isClickable = true
                    setPadding(safeCtx.dp(12f), safeCtx.dp(4f), safeCtx.dp(12f), safeCtx.dp(4f))
                    setShadowLayer(1.4f, 1.2f, 1.0f, Color.BLACK)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (idx > 0) marginStart = safeCtx.dp(8f)
                    }
                    ThemePalette.bindFocusBackground(this, normalBg, focusBg) { hasFocus ->
                        if (hasFocus) ctrl.resetAutoHide()
                    }
                    setOnClickListener {
                        ctrl.hide()
                        onOpenUpProfile(member.mid, member.name, member.face)
                    }
                }
                ctrl.viewVideoStaff.addView(chip)
            }
            ctrl.scrollVideoStaff.visibility = View.VISIBLE
        } else {
            ctrl.scrollVideoStaff.visibility = View.GONE
            ctrl.viewVideoStaff.removeAllViews()
            if (upName.isNotEmpty() && ctx != null) {
                val normalBg = ColorDrawable(Color.TRANSPARENT)
                val focusBg = ThemePalette.roundedDrawable(ThemePalette.focusHighlightColor(ctx), ctx.dpF(8f))
                ctrl.textUpName.text = upName
                ctrl.textUpName.visibility = View.VISIBLE
                ThemePalette.bindFocusBackground(ctrl.textUpName, normalBg, focusBg) { hasFocus ->
                    if (hasFocus) ctrl.resetAutoHide()
                }
                ctrl.textUpName.setOnClickListener {
                    if (upMid.isNotEmpty()) {
                        ctrl.hide()
                        onOpenUpProfile(upMid, upName, "")
                    } else {
                        Toast.makeText(ctx, "正在获取 UP 主信息，请稍后再试", Toast.LENGTH_SHORT).show()
                    }
                }
            } else {
                ctrl.textUpName.visibility = View.GONE
                ctrl.textUpName.setOnClickListener(null)
            }
        }

        val parts = mutableListOf<String>()
        if (viewCount > 0L) parts.add("${FormatUtils.formatCount(viewCount)}次观看")
        if (pubDateSec > 0L) {
            parts.add("发布于: ${FormatUtils.formatPublishTime(pubDateSec)}")
        }
        if (watchingTotal.isNotEmpty()) parts.add("${watchingTotal}人正在看")
        val suffix = parts.joinToString(" · ")
        ctrl.textSubTitle.text = if (!hasMultiStaff && upName.isNotEmpty() && suffix.isNotEmpty()) {
            " · $suffix"
        } else {
            suffix
        }
        ctrl.updateTopMetadataFocusChain()
    }
}
