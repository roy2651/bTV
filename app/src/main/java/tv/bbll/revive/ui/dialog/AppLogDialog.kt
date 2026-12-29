package tv.bbll.revive.ui.dialog

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.bbll.revive.cast.CastDebugLog
import tv.bbll.revive.util.AppLog
import tv.bbll.revive.util.ThemePalette

/**
 * TV-friendly in-app log viewer dialog supporting AppLog, own-PID logcat, and persisted crash logs.
 */
object AppLogDialog {

    enum class Mode(val label: String) {
        APP("应用日志"),
        LOGCAT("进程 Logcat"),
        CRASH("崩溃日志")
    }

    fun show(
        context: Context,
        initialMode: Mode = Mode.APP,
        onDismissed: (() -> Unit)? = null
    ) {
        val dm = context.resources.displayMetrics
        val dp = dm.density
        val focusColor = ThemePalette.focusHighlightColor(context)
        val activeColor = ThemePalette.activeHighlightColor(context)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        var mode = initialMode
        var minLevel: AppLog.Level? = null

        val dialog = TvDialogs.createDialog(context)
        val dialogW = (dm.widthPixels * 0.88f).toInt().coerceAtLeast((640f * dp).toInt())
        val dialogH = (dm.heightPixels * 0.86f).toInt().coerceAtLeast((420f * dp).toInt())

        val container = TvDialogs.createPanel(
            context = context,
            cornerRadiusDp = 12f,
            bgColor = ThemePalette.surfacePanelDarkColor,
            strokeColor = ThemePalette.borderSubtleColor,
            strokeWidthDp = 1f,
            padHDp = 20f,
            padVDp = 16f
        ).apply {
            layoutParams = ViewGroup.LayoutParams(dialogW, dialogH)
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (10f * dp).toInt())
        }
        val titleTv = TextView(context).apply {
            text = "应用日志查看器"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ThemePalette.accentTextColor(context))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(titleTv)

        fun styleBtn(btn: TextView, selected: Boolean) {
            val bg = when {
                btn.hasFocus() -> focusColor
                selected -> activeColor
                else -> Color.parseColor("#FF343846")
            }
            btn.background = GradientDrawable().apply {
                setColor(bg)
                cornerRadius = 6f * dp
            }
        }

        val modeButtons = LinkedHashMap<Mode, TextView>()
        lateinit var levelBtn: TextView
        lateinit var refreshLogs: () -> Unit

        fun makeTopBtn(label: String, isSelected: () -> Boolean = { false }, onClick: () -> Unit): TextView =
            TextView(context).apply {
                text = label
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                isFocusable = true
                isClickable = true
                setPadding((12f * dp).toInt(), (7f * dp).toInt(), (12f * dp).toInt(), (7f * dp).toInt())
                styleBtn(this, isSelected())
                setOnFocusChangeListener { v, _ -> styleBtn(v as TextView, isSelected()) }
                setOnClickListener { onClick() }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = (6f * dp).toInt() }
            }

        Mode.values().forEach { m ->
            val btn = makeTopBtn(m.label, isSelected = { mode == m }) {
                mode = m
                modeButtons.forEach { (k, b) -> styleBtn(b, k == mode) }
                levelBtn.visibility = if (mode == Mode.APP) View.VISIBLE else View.GONE
                refreshLogs()
            }
            modeButtons[m] = btn
            headerRow.addView(btn)
        }

        fun levelLabel(): String = when (minLevel) {
            AppLog.Level.I -> "级别: INFO+"
            AppLog.Level.W -> "级别: WARN+"
            AppLog.Level.E -> "级别: ERROR"
            else -> "级别: 全部"
        }

        levelBtn = makeTopBtn(levelLabel()) {
            minLevel = when (minLevel) {
                null -> AppLog.Level.I
                AppLog.Level.I -> AppLog.Level.W
                AppLog.Level.W -> AppLog.Level.E
                else -> null
            }
            levelBtn.text = levelLabel()
            refreshLogs()
        }
        levelBtn.visibility = if (mode == Mode.APP) View.VISIBLE else View.GONE
        headerRow.addView(levelBtn)

        headerRow.addView(makeTopBtn("刷新") { refreshLogs() })
        headerRow.addView(makeTopBtn("清空") {
            when (mode) {
                Mode.APP -> AppLog.clear()
                Mode.CRASH -> AppLog.clearLastCrash()
                Mode.LOGCAT -> Toast.makeText(context, "进程 Logcat 仅支持刷新读取", Toast.LENGTH_SHORT).show()
            }
            refreshLogs()
        })
        val closeBtn = makeTopBtn("关闭") { dialog.dismiss() }
        headerRow.addView(closeBtn)
        container.addView(headerRow)

        val statusTv = TextView(context).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#FFE0E4F0"))
            setPadding((12f * dp).toInt(), (8f * dp).toInt(), (12f * dp).toInt(), (8f * dp).toInt())
            background = GradientDrawable().apply {
                setColor(ThemePalette.surfaceStatusBarColor)
                cornerRadius = 8f * dp
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8f * dp).toInt() }
        }
        container.addView(statusTv)

        val logTv = TextView(context).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(ThemePalette.textHintColor)
            setLineSpacing(2f * dp, 1f)
            setPadding((12f * dp).toInt(), (10f * dp).toInt(), (12f * dp).toInt(), (10f * dp).toInt())
        }
        val scrollView = ScrollView(context).apply {
            isFocusable = true
            isScrollbarFadingEnabled = false
            background = GradientDrawable().apply {
                setColor(ThemePalette.surfaceLogBgColor)
                cornerRadius = 8f * dp
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(logTv)
        }
        TvDialogs.attachDpadScrollToView(scrollView, stepDp = 240f, allowUpEscapeAtTop = true)
        container.addView(scrollView)

        val webHint = if (CastDebugLog.isRunning && CastDebugLog.listenIp.isNotEmpty()) {
            "网页查看: http://${CastDebugLog.listenIp}:${CastDebugLog.listenPort}/debug"
        } else {
            "网页查看: 开启投屏服务后可用"
        }

        refreshLogs = {
            when (mode) {
                Mode.APP -> {
                    val items = AppLog.snapshot(minLevel = minLevel)
                    statusTv.text = "应用日志: ${items.size} 条（上下键滚动日志） | $webHint"
                    logTv.text = if (items.isEmpty()) "(暂无匹配日志)" else items.joinToString("\n") { it.formatted() }
                    scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
                }
                Mode.LOGCAT -> {
                    statusTv.text = "正在抓取当前进程 Logcat... | $webHint"
                    logTv.text = "加载中..."
                    scope.launch {
                        val out = withContext(Dispatchers.IO) { AppLog.captureProcessLogcat(600) }
                        if (!dialog.isShowing || mode != Mode.LOGCAT) return@launch
                        statusTv.text = "进程 Logcat（最近 600 行，上下键滚动） | $webHint"
                        logTv.text = out
                        scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
                    }
                }
                Mode.CRASH -> {
                    val crash = AppLog.readLastCrash()
                    statusTv.text = "最近一次未捕获崩溃堆栈 | $webHint"
                    logTv.text = crash.ifBlank { "(暂无未捕获崩溃日志)" }
                    scrollView.post { scrollView.fullScroll(View.FOCUS_UP) }
                }
            }
        }

        dialog.setContentView(container)
        dialog.setOnDismissListener {
            scope.cancel()
            onDismissed?.invoke()
        }
        dialog.show()
        dialog.window?.setLayout(dialogW, dialogH)
        refreshLogs()
        scrollView.post { scrollView.requestFocus() }
    }
}
