package tv.bbll.revive.ui.player

import android.widget.Toast
import tv.bbll.revive.R
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.ui.view.exoplayer.MyPlayerSettingView
import java.util.Locale
import kotlin.math.abs

internal object LiveQualityMenu {
    private val defaults = setOf(10000, 400, 250, 150)

    fun options(available: Set<Int>, current: Int): List<Int> =
        (available.ifEmpty { defaults } + current).filter { it > 0 }.sortedDescending()

    fun label(qn: Int) = when (qn) {
        30000 -> "杜比"
        20000 -> "4K"
        15000 -> "2K"
        10000 -> "原画"
        400 -> "蓝光"
        250 -> "超清"
        150 -> "高清"
        80 -> "流畅"
        else -> "画质 $qn"
    }
}

/**
 * Self-contained controller building and dispatching all in-player multi-level settings menus
 * (live quality, VOD quality, playback speed, subtitles, codec, audio track, aspect ratio,
 * complete danmaku settings, and complete playback settings matching SettingsFragment).
 */
internal class PlayerSettingsMenuController(
    private val settingView: MyPlayerSettingView,
    private val appPrefs: AppPreferences,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onSourceSelected(choice: SourceChoice)
        fun getLiveQuality(): Int
        fun getAvailableLiveQualities(): Set<Int>
        fun onLiveQualitySelected(qn: Int)
        fun getSelectedSpeed(): Float
        fun onSpeedSelected(speed: Float)
        fun getSelectedScreenRatio(): String
        fun onScreenRatioSelected(ratio: String)
        fun subtitles(): SubtitleController?
        fun onSubtitleToggled(enabled: Boolean)
        fun onSubtitleStyleChanged()
        fun onCodecChanged()
        fun onSyncChanged(delayMs: Int)
        fun onRefreshChanged(mode: Int)
        fun onContinuationSelected(type: Int)
        fun onPlaySettingsChanged()
        fun isDanmakuEnabled(): Boolean
        fun onDanmakuToggled(enabled: Boolean)
        fun onDanmakuConfigChanged(speedChanged: Boolean)
        fun onDanmakuFilterChanged()
    }

    fun openLiveQualityMenu() {
        val current = callbacks.getLiveQuality()
        val qualities = LiveQualityMenu.options(callbacks.getAvailableLiveQualities(), current)
        val curIdx = qualities.indexOf(current).coerceAtLeast(0)
        val opts = qualities.map { qn ->
            MyPlayerSettingView.Option(
                title = LiveQualityMenu.label(qn),
                isChecked = (qn == current)
            ) {
                settingView.hide()
                callbacks.onLiveQualitySelected(qn)
            }
        }
        settingView.showRootMenu("画质", opts, curIdx)
    }

    fun openMoreMenu(
        live: Boolean,
        series: Boolean,
        continuation: () -> Int,
        onProfile: () -> Unit,
        onInteraction: () -> Unit,
        onLater: () -> Unit,
        onRooms: () -> Unit,
        onLines: () -> Unit,
        onReport: () -> Unit,
        onRelated: () -> Unit,
        onExit: () -> Unit
    ) {
        fun buildOptions(): List<MyPlayerSettingView.Option> {
            val items = mutableListOf<MyPlayerSettingView.Option>()
            fun action(title: String, icon: Int, click: () -> Unit) {
                items += MyPlayerSettingView.Option(title, iconRes = icon) {
                    settingView.hide()
                    click()
                }
            }
            val ratio = MyPlayerSettingView.Option("画面比例", callbacks.getSelectedScreenRatio(),
                R.drawable.icon_screen_ratio, hasSubmenu = true) { showScreenRatioSubMenu() }
            if (live) {
                action("直播选台与关注", R.drawable.icon_order_all_play, onRooms)
                action("切换线路", R.drawable.icon_setting, onLines)
                items += ratio
                items += MyPlayerSettingView.Option("弹幕设置", iconRes = R.drawable.icon_dm_enable, hasSubmenu = true) {
                    showDanmakuSubMenu(push = true)
                }
                action("主播主页", R.drawable.icon_user, onProfile)
            } else {
                items += MyPlayerSettingView.Option("播放器设置", iconRes = R.drawable.player_icon_setting, hasSubmenu = true) {
                    settingView.pushSubMenu("设置", buildMainOptions()) { buildMainOptions() }
                }
                val modes = linkedMapOf(
                    AppPreferences.CONTINUATION_NONE to "播完暂停",
                    ContinuationPlanner.REPEAT_ONE to "单集循环",
                    AppPreferences.CONTINUATION_PLAYLIST_NEXT to "顺序播放",
                    AppPreferences.CONTINUATION_RECOMMENDED to "播放推荐视频",
                    AppPreferences.CONTINUATION_EPISODE_AND_PV to "剧集与 PV 连播"
                )
                val current = continuation()
                items += MyPlayerSettingView.Option(
                    "播放顺序", modes[current].orEmpty(), R.drawable.icon_order_all_play, hasSubmenu = true
                ) {
                    val options = modes.map { (mode, label) ->
                        MyPlayerSettingView.Option(label, isChecked = current == mode) {
                            callbacks.onContinuationSelected(mode)
                            settingView.hide()
                        }
                    }
                    settingView.pushSubMenu("播放顺序", options, modes.keys.indexOf(current).coerceAtLeast(0))
                }
                items += ratio
                if (!series) {
                    action("UP 主主页", R.drawable.icon_user, onProfile)
                    action("点赞、投币、收藏", R.drawable.icon_like, onInteraction)
                    action("加入稍后观看", R.drawable.icon_order_all_play, onLater)
                    action("相关推荐", R.drawable.arrow_down, onRelated)
                }
            }
            items.add(3, MyPlayerSettingView.Option("影音输出", iconRes = R.drawable.icon_setting,
                hasSubmenu = true) {
                fun options() = outputOptions(live, onReport)
                settingView.pushSubMenu("影音输出", options(), rebuild = ::options)
            })
            action("退出播放", R.drawable.icon_close, onExit)
            return items
        }
        settingView.showRootMenu("更多", buildOptions(), rebuild = ::buildOptions)
    }

    private fun outputOptions(live: Boolean, report: () -> Unit): List<MyPlayerSettingView.Option> {
        val items = mutableListOf<MyPlayerSettingView.Option>()
        items += MyPlayerSettingView.Option("显示 / 隐藏播放诊断") { settingView.hide(); report() }
        items += MyPlayerSettingView.Option("音画同步", OutputPolicy.delayLabel(appPrefs.audioDelayMs),
            hasSubmenu = true) { syncMenu(true) }
        fun choose(title: String, names: List<String>, current: Int, select: (Int) -> Unit) {
            items += MyPlayerSettingView.Option(title, names[current], hasSubmenu = true) {
                val rows = names.mapIndexed { index, name ->
                    MyPlayerSettingView.Option(name, isChecked = current == index) {
                        select(index)
                        settingView.popOrHide()
                    }
                }
                settingView.pushSubMenu(title, rows, current)
            }
        }
        if (!live && android.os.Build.VERSION.SDK_INT >= 23) {
            val choices = listOf("关闭", if (android.os.Build.VERSION.SDK_INT >= 30) "仅无缝切换" else "系统默认",
                "自动匹配 · 可能短暂黑屏")
            choose("刷新率", choices, appPrefs.refreshMode) {
                appPrefs.refreshMode = it
                callbacks.onRefreshChanged(it)
            }
        }
        choose("解码兼容", listOf("自动识别", "通用", "雷鸟 / TCL", "坚果投影"), appPrefs.decoderProfile) {
            appPrefs.decoderProfile = it
            Toast.makeText(settingView.context, "重新打开播放器后生效", Toast.LENGTH_SHORT).show()
        }
        return items
    }

    private fun syncMenu(push: Boolean) {
        val ms = appPrefs.audioDelayMs
        val title = OutputPolicy.delayLabel(ms)
        val rows = listOf("声音提前 20 ms" to -20, "声音延后 20 ms" to 20,
            "声音提前 100 ms" to -100, "声音延后 100 ms" to 100, "恢复同步" to 0).map { (label, delta) ->
            MyPlayerSettingView.Option(label) {
                appPrefs.audioDelayMs = if (delta == 0) 0 else appPrefs.audioDelayMs + delta
                callbacks.onSyncChanged(appPrefs.audioDelayMs)
                syncMenu(false)
            }
        }
        if (push) settingView.pushSubMenu(title, rows) else settingView.replaceCurrentMenu(title, rows)
    }

    fun openMainMenu() {
        settingView.showRootMenu("设置", buildMainOptions()) { buildMainOptions() }
    }

    private fun buildMainOptions(): List<MyPlayerSettingView.Option> {
        val subtitleOn = appPrefs.defaultSubtitle
        val codec = appPrefs.videoCodec
        return listOf(
            MyPlayerSettingView.Option(
                title = "播放速度",
                value = "${callbacks.getSelectedSpeed()}x",
                iconRes = R.drawable.exo_styled_controls_speed,
                hasSubmenu = true
            ) { showSpeedSubMenu() },
            MyPlayerSettingView.Option(
                title = "字幕",
                value = if (subtitleOn) "开" else "关",
                iconRes = R.drawable.icon_subtitles,
                hasSubmenu = true
            ) { showSubtitleSubMenu() },
            MyPlayerSettingView.Option(
                title = "视频编码",
                value = codec,
                iconRes = R.drawable.icon_setting,
                hasSubmenu = true
            ) { showCodecSubMenu() },
            MyPlayerSettingView.Option(
                title = "画面比例",
                value = callbacks.getSelectedScreenRatio(),
                iconRes = R.drawable.icon_screen_ratio,
                hasSubmenu = true
            ) { showScreenRatioSubMenu() },
            MyPlayerSettingView.Option(
                title = "弹幕设置",
                value = "",
                iconRes = R.drawable.icon_dm_enable,
                hasSubmenu = true
            ) { showDanmakuSubMenu(push = true) },
            MyPlayerSettingView.Option(
                title = "播放设置",
                value = "",
                iconRes = R.drawable.icon_play,
                hasSubmenu = true
            ) { showPlaySettingsSubMenu(push = true) }
        )
    }

    fun openVodSourceMenu(menu: VodQualityMenu.Menu) {
        val choice = menu.choice
        val options = mutableListOf<MyPlayerSettingView.Option>()
        val automatic = choice.quality == null
        options += MyPlayerSettingView.Option(
            "自动最佳", if (automatic) menu.qualityLabel else "", isChecked = automatic
        ) { selectSource(choice, choice.copy(quality = null)) }
        menu.audio?.let { audio ->
            val prefix = if (choice.audioId == null) "自动 · " else ""
            options += MyPlayerSettingView.Option(
                VodQualityMenu.AUDIO_TITLE, prefix + audio.label, hasSubmenu = true
            ) { openAudioMenu(menu, audio) }
        }
        for (row in menu.qualities) {
            options += MyPlayerSettingView.Option(
                title = row.title,
                value = if (automatic && row.current) "正在播放" else row.hint,
                isChecked = row.quality == choice.quality,
                muted = !row.selectable
            ) {
                if (row.selectable) selectSource(choice, choice.copy(quality = row.quality))
                else Toast.makeText(settingView.context, "${row.title} · ${row.hint}", Toast.LENGTH_SHORT).show()
            }
        }
        settingView.showRootMenu(VodQualityMenu.title(menu.audio), options, options.indexOfFirst { it.isChecked }.coerceAtLeast(0))
    }

    private fun openAudioMenu(menu: VodQualityMenu.Menu, current: AudioTrack) {
        val choice = menu.choice
        val automatic = choice.audioId == null
        val options = mutableListOf<MyPlayerSettingView.Option>()
        options += MyPlayerSettingView.Option(
            "自动最佳", if (automatic) current.label else "", isChecked = automatic
        ) { selectSource(choice, choice.copy(audioId = null)) }
        for (track in menu.audioTracks) {
            val hint = when {
                !track.supported -> "设备不支持"
                automatic && track.id == current.id -> "正在播放"
                else -> ""
            }
            options += MyPlayerSettingView.Option(
                track.label, hint, isChecked = choice.audioId == track.id, muted = !track.supported
            ) {
                if (track.supported) selectSource(choice, choice.copy(audioId = track.id))
                else Toast.makeText(settingView.context, "${track.label} · $hint", Toast.LENGTH_SHORT).show()
            }
        }
        settingView.pushSubMenu(VodQualityMenu.AUDIO_TITLE, options, options.indexOfFirst { it.isChecked }.coerceAtLeast(0))
    }

    private fun selectSource(current: SourceChoice, selected: SourceChoice) {
        settingView.hide()
        if (current != selected) callbacks.onSourceSelected(selected)
    }

    private fun showSpeedSubMenu() {
        val current = callbacks.getSelectedSpeed()
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val curIdx = speeds.indexOfFirst { abs(it - current) < 0.05f }.coerceAtLeast(0)
        val items = speeds.map { sp ->
            MyPlayerSettingView.Option(
                title = "${sp}x",
                isChecked = abs(sp - current) < 0.05f
            ) {
                callbacks.onSpeedSelected(sp)
                settingView.popOrHide()
            }
        }
        settingView.pushSubMenu("播放速度", items, curIdx)
    }

    private fun showSubtitleSubMenu() {
        val focus = if (appPrefs.defaultSubtitle) (callbacks.subtitles()?.selected ?: 0) + 1 else 0
        settingView.pushSubMenu("字幕", subtitleOptions(), focus, ::subtitleOptions)
    }

    private fun subtitleOptions(): List<MyPlayerSettingView.Option> {
        val cur = appPrefs.defaultSubtitle
        val control = callbacks.subtitles()
        val tracks = control?.names.orEmpty()
        val items = mutableListOf<MyPlayerSettingView.Option>()
        items += MyPlayerSettingView.Option("关闭字幕", isChecked = !cur) {
            appPrefs.defaultSubtitle = false
            callbacks.onSubtitleToggled(false)
            settingView.popOrHide()
        }
        tracks.ifEmpty { listOf("开启字幕 · 暂无可选轨道") }.forEachIndexed { index, name ->
            items += MyPlayerSettingView.Option(name, isChecked = cur && control?.selected == index) {
                appPrefs.defaultSubtitle = true
                if (tracks.isNotEmpty()) control?.select(index)
                callbacks.onSubtitleToggled(true)
                settingView.popOrHide()
            }
        }
        if (control != null && tracks.isNotEmpty()) {
            fun label(ms: Long) = if (ms == 0L) "同步" else (if (ms < 0) "提前" else "延后") + " ${abs(ms)} ms"
            items += MyPlayerSettingView.Option("字幕时间", label(control.offsetMs), hasSubmenu = true) {
                val offsets = (-20..20).map { it * 250L }
                settingView.pushSubMenu("字幕时间", offsets.map { offset ->
                    MyPlayerSettingView.Option(label(offset), isChecked = offset == control.offsetMs) {
                        control.offsetMs = offset
                        settingView.popOrHide()
                    }
                }, offsets.indexOf(control.offsetMs))
            }
        }
        fun style(title: String, choices: List<String>, selected: Int, save: (Int) -> Unit) {
            val current = selected.coerceIn(choices.indices)
            items += MyPlayerSettingView.Option(title, choices[current], hasSubmenu = true) {
                settingView.pushSubMenu(title, choices.mapIndexed { index, label ->
                    MyPlayerSettingView.Option(label, isChecked = index == current) {
                        save(index)
                        callbacks.onSubtitleStyleChanged()
                        settingView.popOrHide()
                    }
                }, current)
            }
        }
        val sizes = listOf(35, 40, 45, 50, 55)
        style("字幕字号", sizes.map { it.toString() }, sizes.indexOf(appPrefs.subtitleFontSize)) {
            appPrefs.subtitleFontSize = sizes[it]
        }
        style("字幕颜色", SubtitleController.colors.map { it.first }, appPrefs.subtitleColor) {
            appPrefs.subtitleColor = it
        }
        style("字幕位置", SubtitleController.placements, appPrefs.subtitlePosition) {
            appPrefs.subtitlePosition = it
        }
        return items
    }

    private fun showCodecSubMenu() {
        val codecs = listOf("HEVC", "AVC", "AV1")
        val cur = appPrefs.videoCodec
        val curIdx = codecs.indexOf(cur).coerceAtLeast(0)
        val items = codecs.map { c ->
            MyPlayerSettingView.Option(title = c, isChecked = (c == cur)) {
                appPrefs.videoCodec = c
                settingView.hide()
                callbacks.onCodecChanged()
            }
        }
        settingView.pushSubMenu("视频编码", items, curIdx)
    }

    private fun showScreenRatioSubMenu() {
        val current = callbacks.getSelectedScreenRatio()
        val ratios = listOf("自适应", "填充", "拉伸", "16:9", "4:3")
        val curIdx = ratios.indexOf(current).coerceAtLeast(0)
        val items = ratios.map { r ->
            MyPlayerSettingView.Option(title = r, isChecked = (r == current)) {
                callbacks.onScreenRatioSelected(r)
                settingView.popOrHide()
            }
        }
        settingView.pushSubMenu("画面比例", items, curIdx)
    }

    private fun buildDanmakuOptions(): List<MyPlayerSettingView.Option> {
        val dmOn = callbacks.isDanmakuEnabled()
        val alpha = appPrefs.dmAlpha
        val fontSize = appPrefs.dmFontSize
        val area = appPrefs.dmScreenArea
        val speed = appPrefs.dmSpeed
        val allowTop = appPrefs.dmAllowTop
        val allowBottom = appPrefs.dmAllowBottom
        val blockLevel = appPrefs.dmBlockLevel
        val allowColor = appPrefs.dmAllowColor

        return listOf(
            MyPlayerSettingView.Option("弹幕开关", toggleState = dmOn) {
                callbacks.onDanmakuToggled(!dmOn)
                showDanmakuSubMenu(push = false, focusIndex = 0)
            },
            MyPlayerSettingView.Option("弹幕透明度", String.format(Locale.US, "%.2f", alpha), hasSubmenu = true) {
                val opts = listOf(0.4f, 0.6f, 0.8f, 1.0f)
                val curIdx = opts.indexOfFirst { abs(it - alpha) < 0.05f }.coerceAtLeast(0)
                settingView.pushSubMenu("弹幕透明度", opts.map { v ->
                    MyPlayerSettingView.Option(
                        String.format(Locale.US, "%.2f", v),
                        isChecked = abs(v - alpha) < 0.05f
                    ) {
                        appPrefs.dmAlpha = v
                        callbacks.onDanmakuConfigChanged(false)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("弹幕字体大小", fontSize.toString(), hasSubmenu = true) {
                val opts = (30..55).toList()
                val curIdx = opts.indexOf(fontSize.coerceIn(30, 55)).coerceAtLeast(0)
                settingView.pushSubMenu("弹幕字体大小", opts.map { sz ->
                    MyPlayerSettingView.Option(sz.toString(), isChecked = (sz == fontSize)) {
                        appPrefs.dmFontSize = sz
                        callbacks.onDanmakuConfigChanged(false)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("弹幕占屏比", area, hasSubmenu = true) {
                val opts = listOf("1/4", "1/2", "3/4", "全屏")
                val curIdx = opts.indexOf(area).coerceAtLeast(0)
                settingView.pushSubMenu("弹幕占屏比", opts.map { a ->
                    MyPlayerSettingView.Option(a, isChecked = (a == area)) {
                        appPrefs.dmScreenArea = a
                        callbacks.onDanmakuConfigChanged(false)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("弹幕速度", speed.toString(), hasSubmenu = true) {
                val opts = listOf(1, 2, 3, 4, 5)
                val curIdx = opts.indexOf(speed).coerceAtLeast(0)
                settingView.pushSubMenu("弹幕速度", opts.map { sp ->
                    MyPlayerSettingView.Option(sp.toString(), isChecked = (sp == speed)) {
                        appPrefs.dmSpeed = sp
                        callbacks.onDanmakuConfigChanged(true)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("允许顶部悬停弹幕", toggleState = allowTop) {
                appPrefs.dmAllowTop = !allowTop
                callbacks.onDanmakuFilterChanged()
                showDanmakuSubMenu(push = false, focusIndex = 5)
            },
            MyPlayerSettingView.Option("允许底部悬停弹幕", toggleState = allowBottom) {
                appPrefs.dmAllowBottom = !allowBottom
                callbacks.onDanmakuFilterChanged()
                showDanmakuSubMenu(push = false, focusIndex = 6)
            },
            MyPlayerSettingView.Option("弹幕智能屏蔽等级", AppPreferences.dmBlockLabel(blockLevel), hasSubmenu = true) {
                val opts = listOf(0, 1, 3, 5, 7, 9)
                val curIdx = opts.indexOf(blockLevel).coerceAtLeast(0)
                settingView.pushSubMenu("弹幕智能屏蔽等级", opts.map { lv ->
                    MyPlayerSettingView.Option(
                        AppPreferences.dmBlockLabel(lv),
                        isChecked = (lv == blockLevel)
                    ) {
                        appPrefs.dmBlockLevel = lv
                        callbacks.onDanmakuFilterChanged()
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("允许会员彩色弹幕", toggleState = allowColor) {
                appPrefs.dmAllowColor = !allowColor
                callbacks.onDanmakuFilterChanged()
                showDanmakuSubMenu(push = false, focusIndex = 8)
            }
        )
    }

    private fun showDanmakuSubMenu(push: Boolean, focusIndex: Int = 0) {
        val items = buildDanmakuOptions()
        if (push) {
            settingView.pushSubMenu("弹幕设置", items, focusIndex) { buildDanmakuOptions() }
        } else {
            settingView.replaceCurrentMenu("弹幕设置", items, focusIndex) { buildDanmakuOptions() }
        }
    }

    private fun buildPlaySettingsOptions(): List<MyPlayerSettingView.Option> {
        val defaultSpeed = appPrefs.defaultPlaySpeed
        val continuation = appPrefs.continuationPlayType
        val exitAfterPlay = appPrefs.exitPlayerAfterPlay
        val showSeek = appPrefs.showSeekButtons
        val videoCodec = appPrefs.videoCodec
        val defaultSub = appPrefs.defaultSubtitle
        val subFontSize = appPrefs.subtitleFontSize
        val showDebug = appPrefs.showDebug
        val showVideoDetail = appPrefs.showVideoDetail
        val showBottomProgress = appPrefs.showBottomProgressBar
        val simpleKey = appPrefs.simpleKeyPress
        val coinCount = appPrefs.defaultCoinCount
        val showPrevNext = appPrefs.showPrevNextButtons
        val showDmBtn = appPrefs.showDmSwitchButton
        val seekInterval = appPrefs.seekIntervalSec
        val highEnergy = appPrefs.showHighEnergyProgress
        val skipIntro = appPrefs.skipIntroOutro
        val showClock = appPrefs.showClockInPlayer

        return listOf(
            MyPlayerSettingView.Option(
                "默认播放速度",
                String.format(Locale.US, "%.2g", defaultSpeed),
                hasSubmenu = true
            ) {
                val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                val curIdx = speeds.indexOfFirst { abs(it - defaultSpeed) < 0.05f }.coerceAtLeast(0)
                settingView.pushSubMenu("默认播放速度", speeds.map { sp ->
                    MyPlayerSettingView.Option("${sp}x", isChecked = abs(sp - defaultSpeed) < 0.05f) {
                        appPrefs.defaultPlaySpeed = sp
                        callbacks.onSpeedSelected(sp)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option(
                "播放完成后",
                AppPreferences.continuationLabel(continuation),
                hasSubmenu = true
            ) {
                val opts = listOf(
                    "什么都不做",
                    "播放推荐视频",
                    "播放列表中的下一个",
                    "播放剧集和 PV 中的下一个"
                )
                val curIdx = continuation.coerceIn(0, opts.lastIndex)
                settingView.pushSubMenu("播放完成后", opts.mapIndexed { idx, label ->
                    MyPlayerSettingView.Option(label, isChecked = (idx == curIdx)) {
                        appPrefs.continuationPlayType = idx
                        callbacks.onContinuationSelected(idx)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("都播完后退出播放器", toggleState = exitAfterPlay) {
                appPrefs.exitPlayerAfterPlay = !exitAfterPlay
                showPlaySettingsSubMenu(push = false)
            },
            MyPlayerSettingView.Option("显示快进快退按钮", toggleState = showSeek) {
                appPrefs.showSeekButtons = !showSeek
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false)
            },
            MyPlayerSettingView.Option("视频编码", videoCodec, hasSubmenu = true) {
                val opts = listOf("HEVC", "AVC", "AV1")
                val curIdx = opts.indexOf(videoCodec).coerceAtLeast(0)
                settingView.pushSubMenu("视频编码", opts.map { c ->
                    MyPlayerSettingView.Option(c, isChecked = (c == videoCodec)) {
                        appPrefs.videoCodec = c
                        callbacks.onCodecChanged()
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("默认启用字幕", toggleState = defaultSub) {
                val next = !defaultSub
                appPrefs.defaultSubtitle = next
                callbacks.onSubtitleToggled(next)
                showPlaySettingsSubMenu(push = false)
            },
            MyPlayerSettingView.Option("字幕字号", subFontSize.toString(), hasSubmenu = true) {
                val sizes = listOf(35, 40, 45, 50, 55)
                val curIdx = sizes.indexOf(subFontSize).coerceAtLeast(0)
                settingView.pushSubMenu("字幕字号", sizes.map { sz ->
                    MyPlayerSettingView.Option(sz.toString(), isChecked = (sz == subFontSize)) {
                        appPrefs.subtitleFontSize = sz
                        callbacks.onSubtitleStyleChanged()
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("显示视频调试信息", toggleState = showDebug) {
                appPrefs.showDebug = !showDebug
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false)
            },
            MyPlayerSettingView.Option("显示视频详情页", toggleState = showVideoDetail) {
                appPrefs.showVideoDetail = !showVideoDetail
                showPlaySettingsSubMenu(push = false)
            },
            MyPlayerSettingView.Option("显示底部常驻进度条", toggleState = showBottomProgress) {
                appPrefs.showBottomProgressBar = !showBottomProgress
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false)
            },
            MyPlayerSettingView.Option("简化操作按键", toggleState = simpleKey) {
                appPrefs.simpleKeyPress = !simpleKey
                showPlaySettingsSubMenu(push = false)
            },
            MyPlayerSettingView.Option("默认投币数", coinCount.toString(), hasSubmenu = true) {
                val opts = listOf(1, 2)
                val curIdx = if (coinCount == 1) 0 else 1
                settingView.pushSubMenu("默认投币数", opts.map { c ->
                    MyPlayerSettingView.Option(c.toString(), isChecked = (c == coinCount)) {
                        appPrefs.defaultCoinCount = c
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("显示上下集切换按钮", toggleState = showPrevNext) {
                appPrefs.showPrevNextButtons = !showPrevNext
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false)
            },
            MyPlayerSettingView.Option("显示弹幕开关按钮", toggleState = showDmBtn) {
                appPrefs.showDmSwitchButton = !showDmBtn
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false)
            },
            MyPlayerSettingView.Option("快进快退时间间隔", "${seekInterval}s", hasSubmenu = true) {
                val opts = listOf(5, 10, 15, 30)
                val curIdx = opts.indexOf(seekInterval).coerceAtLeast(0)
                settingView.pushSubMenu("快进快退时间间隔", opts.map { sec ->
                    MyPlayerSettingView.Option("${sec}s", isChecked = (sec == seekInterval)) {
                        appPrefs.seekIntervalSec = sec
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("高能进度条", toggleState = highEnergy) {
                appPrefs.showHighEnergyProgress = !highEnergy
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false)
            },
            MyPlayerSettingView.Option("跳过片头片尾", toggleState = skipIntro) {
                appPrefs.skipIntroOutro = !skipIntro
                showPlaySettingsSubMenu(push = false)
            },
            MyPlayerSettingView.Option("播放时显示时间", toggleState = showClock) {
                appPrefs.showClockInPlayer = !showClock
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false)
            }
        )
    }

    private fun showPlaySettingsSubMenu(push: Boolean) {
        val items = buildPlaySettingsOptions()
        if (push) {
            settingView.pushSubMenu("播放设置", items) { buildPlaySettingsOptions() }
        } else {
            settingView.replaceCurrentMenu("播放设置", items) { buildPlaySettingsOptions() }
        }
    }
}
