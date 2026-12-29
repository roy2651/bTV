package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout
import android.widget.TextView

/** Works with just a D-pad. No dependency on a system keyboard or paired phone. */
internal object LiveRoomDialog {
    fun show(context: Context, openRoom: (Long) -> Unit): Dialog {
        val dialog = TvDialogs.createDialog(context)
        val scale = context.resources.displayMetrics.heightPixels / 1080f
        fun px(value: Int) = (value * scale).toInt()
        val panel = TvDialogs.createPanel(context, padHDp = 0f, padVDp = 0f)
        panel.setPadding(px(38), px(22), px(38), px(32))
        fun label(caption: String, fontSize: Int, height: Int) = TextView(context).apply {
            text = caption
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(fontSize).toFloat())
            panel.addView(this, MATCH_PARENT, px(height))
        }
        label("直播间直达", 36, 70)
        val display = label("请输入房间号", 42, 90)
        val digits = StringBuilder()
        fun key(value: String) {
            when (value) {
                "删除" -> if (digits.isNotEmpty()) digits.deleteCharAt(digits.lastIndex)
                "清空" -> digits.clear()
                "进入直播间" -> {
                    val id = digits.toString().toLongOrNull()
                    if (id == null || id <= 0L) {
                        display.text = "请输入有效的房间号"
                        return
                    }
                    dialog.dismiss()
                    openRoom(id)
                    return
                }
                else -> if (digits.length < 18) digits.append(value)
            }
            display.text = digits.toString().ifBlank { "请输入房间号" }
        }
        var first: View? = null
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "清空", "0", "删除", "进入直播间")
        keys.chunked(3).forEach { group ->
            val row = LinearLayout(context)
            panel.addView(row, MATCH_PARENT, px(104))
            group.forEach { value ->
                val button = TvDialogs.makeActionButton(
                    context, value, normalColor = if (group.size == 1) 0xff344573.toInt() else 0xff343946.toInt(),
                    padHDp = 0f, padVDp = 0f
                ) { key(value) }
                button.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(34).toFloat())
                row.addView(button, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply {
                    val gap = px(7)
                    setMargins(gap, gap, gap, gap)
                })
                if (first == null) first = button
            }
        }
        dialog.setOnKeyListener { _, code, event ->
            val value = when (code) {
                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> (code - KeyEvent.KEYCODE_0).toString()
                in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> (code - KeyEvent.KEYCODE_NUMPAD_0).toString()
                KeyEvent.KEYCODE_DEL -> "删除"
                KeyEvent.KEYCODE_NUMPAD_ENTER -> "进入直播间"
                else -> return@setOnKeyListener false
            }
            if (event.action == KeyEvent.ACTION_DOWN) key(value)
            true
        }
        TvDialogs.showWithWidthRatio(dialog, panel, 0.37f)
        first?.requestFocus()
        return dialog
    }
}
