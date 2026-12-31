package tv.bbll.revive.ui.fragment

import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.bumptech.glide.Glide
import tv.bbll.revive.model.WatchEntry
import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.network.GsonExt.optInt
import tv.bbll.revive.network.GsonExt.optStr
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.ui.player.ContinuationPlanner
import tv.bbll.revive.ui.player.ContinuationPlanner.NextAction.PlayPgcEpisode
import tv.bbll.revive.util.FormatUtils
import tv.bbll.revive.util.dp

internal fun episodeIndex(ids: List<Long>, requested: Long, previous: Long, finished: Boolean): Int {
    if (requested > 0) return ids.indexOf(requested)
    val last = ids.indexOf(previous)
    if (finished && last >= 0 && last < ids.lastIndex) return last + 1
    return if (last >= 0) last else if (ids.isEmpty()) -1 else 0
}

internal fun Fragment.showSavedSeries(launcher: PgcEpisodeLauncher) {
    val shows = (activity as? MainActivity)?.library?.list("shows") ?: return
    if (shows.isEmpty()) return notice("在作品详情中选择「本机收藏」即可添加")
    actions("本机收藏", shows.map { it.title to { launcher.open(it.season, it.title) } })
}

internal fun Fragment.showSeason(act: MainActivity, show: EpisodesDetailModel, requested: Long, fallback: String) {
    val id = show.season_id
    val library = act.library
    val account = library.owner
    val title = show.title.orEmpty().ifBlank { show.season_title.orEmpty() }.ifBlank { fallback }
    val byId = show.episodes.orEmpty().filterNotNull().associateBy { it.id }
    val episodes = ContinuationPlanner.pgcEpisodes(show, id, false)
    val mainIds = episodes.map { it.epId }.toSet()
    val bonus = ContinuationPlanner.pgcEpisodes(show, id, true).filterNot { it.epId in mainIds }
        .distinctBy { if (it.epId > 0) "ep${it.epId}" else "${it.aid}${it.bvid}" }
    val cloud = show.user_status?.progress
    val local = library.find(0, "", season = id)
    val previous = local?.ep ?: cloud?.last_ep_id ?: 0L
    fun mark(ep: Long): WatchEntry? {
        if (ep <= 0) return null
        return library.find(0, "", ep) ?: cloud?.takeIf { it.last_ep_id == ep }?.let {
            WatchEntry(ep = ep, season = id, position = it.last_time)
        }
    }
    val main = episodes.getOrNull(episodeIndex(episodes.map { it.epId }, requested, previous, mark(previous)?.finished == true))
        ?: bonus.firstOrNull { requested > 0 && it.epId == requested }
    if (requested > 0 && main == null) return notice("所选集数不属于该作品，请刷新后重试")
    val dialog = TvDialogs.createDialog(act)
    val panel = TvDialogs.createPanel(act)
    val row = LinearLayout(act)
    val poster = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    val coverUrl = tv.bbll.revive.util.ImageUrlUtils.normalizeHttps(show.cover)
    Glide.with(this).load(coverUrl).into(poster)
    row.addView(poster, LinearLayout.LayoutParams(act.dp(153f), act.dp(218f)))
    val info = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    row.addView(info, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = act.dp(22f) })
    fun line(value: String, size: Float = 15f, count: Int = 1, color: Int = Color.LTGRAY) {
        if (value.isBlank()) return
        info.addView(TextView(act).apply {
            text = value
            textSize = size
            maxLines = count
            ellipsize = TextUtils.TruncateAt.END
            if (size > 20) setTypeface(null, Typeface.BOLD)
            setTextColor(color)
            setPadding(0, 0, 0, act.dp(6f))
        })
    }
    fun badge(ep: Long): String {
        val e = byId[ep] ?: return ""
        return listOfNotNull(e.badge?.takeIf { it.isNotBlank() },
            "可试看".takeIf { e.rights?.optInt("allow_preview") == 1 || show.rights?.optInt("is_preview") == 1 }).distinct().joinToString(" · ")
    }
    line(title, 25f, color = Color.WHITE)
    val score = show.rating?.score?.takeIf { (it.toDoubleOrNull() ?: 0.0) > 0 }?.let { "评分 $it" }
    val year = show.publish?.optStr("pub_time")?.take(4)
    val area = show.areas.orEmpty().joinToString(" / ") { it.optStr("name") }
    line(listOfNotNull(score, year, area, show.styles.orEmpty().joinToString(" / "))
        .filter { it.isNotEmpty() }.joinToString("    "), 16f, color = Color.rgb(210, 190, 255))
    val director = show.staff.orEmpty().lineSequence().firstOrNull { "导演" in it }.orEmpty()
    line(director)
    if (!show.actors.isNullOrBlank()) line("主演  " + show.actors.replace('\n', ' '))
    line(show.evaluate.orEmpty(), 14f, 3)
    val newEp = show.new_ep
    val isNew = previous > 0 && episodes.indexOfFirst { it.epId == newEp?.id } > episodes.indexOfFirst { it.epId == previous } &&
        mark(newEp?.id ?: 0) == null
    val price = show.payment?.optStr("price")?.takeIf { (it.toDoubleOrNull() ?: 0.0) > 0 }
    line(listOfNotNull("有新集".takeIf { isNew }, newEp?.desc, main?.let { badge(it.epId) },
        price?.let { "单片 ¥$it" }).filter { it.isNotBlank() }.joinToString("    "), color = Color.rgb(255, 210, 142))
    panel.addView(row)
    fun play(ep: PlayPgcEpisode) {
        if (act.supportFragmentManager.isStateSaved || account != library.owner) return
        dialog.dismiss()
        val label = ep.title.let { if (it.startsWith(title)) it else "$title  $it" }
        if (ep.isPgcEp) act.openPgcPlayer(ep.epId, id, ep.cid, ep.aid, label, mark(ep.epId)?.resume ?: 0)
        else act.openVideoPlayer(ep.bvid, ep.aid, ep.cid, label)
    }
    fun pick(name: String, list: List<PlayPgcEpisode>) {
        val labels = list.map { ep ->
            val watched = mark(ep.epId)
            val state = when {
                watched?.finished == true -> "已看完"
                watched != null && watched.resume > 0 -> FormatUtils.formatDuration(watched.resume)
                else -> ""
            }
            listOf(ep.title.removePrefix(show.season_title.orEmpty()).trimStart(' ', '-'), badge(ep.epId), state)
                .filter { it.isNotEmpty() }.joinToString("    ")
        }
        TvDialogs.showOptionList(act, name, labels, list.indexOf(main)) { play(list[it]) }
    }
    val buttons = LinearLayout(act)
    fun button(label: String, click: () -> Unit): TextView {
        val v = TvDialogs.makeActionButton(act, label, padHDp = 13f, textSp = 15f, onClick = click)
        buttons.addView(v, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = act.dp(9f) })
        return v
    }
    if (main != null) {
        val pos = mark(main.epId)?.resume ?: 0
        val label = when {
            main in bonus -> "预告"
            show.type == 2 -> byId[main.epId]?.title.orEmpty().take(8)
            episodes.size > 1 -> "第 ${episodes.indexOf(main) + 1} 集"
            else -> ""
        }
        button(if (pos > 0) "继续 $label  ${FormatUtils.formatDuration(pos)}" else "播放 $label") { play(main) }
    }
    if (episodes.isNotEmpty()) button("正片 · ${episodes.size}") { pick("正片", episodes) }
    if (bonus.isNotEmpty()) button("预告与花絮") { pick("预告与花絮", bonus) }
    var followed = show.user_status?.follow == 1
    var busy = false
    val followLabel = if (show.type == 1 || show.type == 4) "追番" else "追剧"
    fun followText() = if (followed) "取消$followLabel" else followLabel
    val follow = button(followText()) {}
    follow.setOnClickListener {
        if (busy || view == null || account != library.owner) return@setOnClickListener
        if (account <= 0) return@setOnClickListener notice("请先登录")
        busy = true
        accountAction("已${followText()}", { followSeries(id, !followed).also { busy = false } }) {
            followed = !followed
            follow.text = followText()
        }
    }
    var saved = library.list("shows").any { it.season == id }
    fun saveText() = if (saved) "取消本机收藏" else "本机收藏"
    val save = button(saveText()) {}
    save.setOnClickListener {
        if (account != library.owner) return@setOnClickListener
        if (saved) library.remove("shows", id)
        else library.remember("shows", WatchEntry(season = id, title = title, cover = show.cover.orEmpty()), 200)
        saved = !saved
        save.text = saveText()
    }
    panel.addView(android.widget.HorizontalScrollView(act).apply {
        isFocusable = false
        addView(buttons)
    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = act.dp(18f) })
    val backdrop = DetailBackdrop(act).apply {
        background = panel.background
        clipToOutline = true
        panel.background = null
        addView(panel, android.widget.FrameLayout.LayoutParams(-1, -2))
        load(coverUrl)
    }
    TvDialogs.showWithWidthRatio(dialog, backdrop, .9f)
    buttons.getChildAt(0)?.requestFocus()
}
