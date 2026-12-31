package tv.bbll.revive.ui.fragment

import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaKind
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.util.dp

internal fun Fragment.actions(title: String, options: List<Pair<String, () -> Unit>>, focus: Int = -1) {
    if (options.isEmpty() || view == null) return
    val host = activity as? MainActivity ?: return
    val mid = host.library.owner
    TvDialogs.showOptionList(requireContext(), title, options.map { it.first }, -1, focusIndex = focus) {
        if (isResumed && host.library.owner == mid && !host.supportFragmentManager.isStateSaved) options[it].second()
    }
}

internal fun Fragment.notice(message: String) {
    context?.let { Toast.makeText(it, message, Toast.LENGTH_SHORT).show() }
}

internal fun Fragment.accountAction(success: String, request: suspend BiliExtApi.() -> BiliExtApi.ApiOpResult,
                                    done: () -> Unit = {}) {
    val library = (activity as? MainActivity)?.library ?: return
    val mid = library.owner
    if (mid <= 0) return notice("请先登录")
    viewLifecycleOwner.lifecycleScope.launch {
        val result = get<BiliExtApi>().request()
        if (library.owner != mid) return@launch
        notice(if (result.ok) success else result.message.ifBlank { "操作失败，请稍后重试" })
        if (result.ok) done()
    }
}

internal fun Fragment.newFolder(done: () -> Unit) {
    val library = (activity as? MainActivity)?.library ?: return
    val mid = library.owner
    TvDialogs.input(requireContext(), "新建私密收藏夹") { name ->
        if (isResumed && library.owner == mid) accountAction("已创建", { createFolder(name) }, done)
    }
}

internal fun Fragment.chooseFolders(aid: Long, changed: () -> Unit = {}) {
    val act = activity as? MainActivity ?: return
    val mid = act.library.owner
    if (mid <= 0) return notice("请先登录")
    if (aid <= 0) return notice("缺少视频编号")
    val stack = act.supportFragmentManager.backStackEntryCount
    fun active() = isResumed && act.library.owner == mid && !act.supportFragmentManager.isStateSaved &&
        stack == act.supportFragmentManager.backStackEntryCount
    viewLifecycleOwner.lifecycleScope.launch {
        val folders = get<BiliExtApi>().folders(mid, aid)
        if (!active()) return@launch
        if (folders == null) return@launch notice("收藏夹加载失败，请重试")
        val original = folders.filter { it.selected }.map { it.id }.toSet()
        val selected = original.toMutableSet()
        val dialog = TvDialogs.createDialog(act)
        val panel = TvDialogs.createPanel(act)
        val column = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(act).apply { addView(column) }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, minOf(act.dp(262f), act.dp(54f) * folders.size)))
        folders.forEach { folder ->
            fun label() = (if (folder.id in selected) "✓  " else "○  ") + folder.title
            val option = TvDialogs.makeActionButton(act, label()) {}
            option.isSingleLine = true
            option.setOnClickListener {
                if (!selected.add(folder.id)) selected.remove(folder.id)
                option.text = label()
            }
            column.addView(option, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = act.dp(6f) })
        }
        val buttons = LinearLayout(act)
        buttons.addView(TvDialogs.makeActionButton(act, "保存选择") {
            dialog.dismiss()
            if (selected != original && active())
                accountAction("已更新收藏", { setFolders(aid, selected - original, original - selected) }, changed)
        })
        buttons.addView(TvDialogs.makeActionButton(act, "＋ 新建收藏夹") {
            dialog.dismiss()
            if (active()) newFolder { if (active()) chooseFolders(aid, changed) }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(10f) })
        panel.addView(buttons)
        TvDialogs.showWithWidthRatio(dialog, panel, .54f)
    }
}

private fun MediaCardItem.authorKey() = upMid.takeIf { (it.toLongOrNull() ?: 0) > 0 } ?: upName
private fun MediaCardItem.contentKey() = bvid.ifBlank { "av$aid" }

internal fun List<MediaCardItem>.personalized(rules: Set<String>): List<MediaCardItem> {
    if (rules.isEmpty()) return this
    val keys = rules.map { it.substringBefore('|') }.toSet()
    val words = keys.filter { it.startsWith("词/") }.map { it.drop(2) }
    return filter { card ->
        val author = card.authorKey()
        "视频/${card.contentKey()}" !in keys && "屏蔽/$author" !in keys &&
            ("减少/$author" !in keys || (card.contentKey().hashCode() and 3) == 0) &&
            words.none { card.title.contains(it, ignoreCase = true) }
    }
}

internal fun Fragment.ruleSettings(refresh: () -> Unit) {
    val lib = (activity as? MainActivity)?.library ?: return
    val mid = lib.owner
    val rules = lib.rules().sorted()
    actions("本机推荐管理 · 选择规则解除", listOf<Pair<String, () -> Unit>>("＋ 屏蔽标题关键词" to {
        TvDialogs.input(requireContext(), "屏蔽标题关键词") { word ->
            if (!isResumed || mid != lib.owner) return@input
            if ('|' !in word) { lib.rule("词/$word", true); refresh() } else notice("关键词不能包含 |")
        }
    }) + rules.map { rule ->
        val label = rule.substringBefore("/") + " · " + rule.substringAfter('|', rule.substringAfter('/'))
        "解除   $label" to { lib.rule(rule, false); refresh() }
    })
}

internal fun Fragment.videoActions(card: MediaCardItem, refresh: (() -> Unit)? = null,
                                   remove: (() -> Unit)? = null, verify: (() -> Unit)? = null, inPlayer: Boolean = false,
                                   foldersChanged: () -> Unit = {}): Boolean {
    val act = activity as? MainActivity ?: return false
    val options = mutableListOf<Pair<String, () -> Unit>>()
    if (verify != null) options += "核实片源规格" to verify
    if (remove != null) options += "移除…" to remove
    if (card.kind == MediaKind.VIDEO) {
        if (card.aid > 0) {
            if (card.feedId !is tv.bbll.revive.ui.adapter.FeedEntryId.WatchLater)
                options += "加入稍后观看" to { accountAction("已加入稍后观看", { addLater(card.aid) }) }
            options += "选择收藏夹" to { chooseFolders(card.aid, foldersChanged) }
        }
        if (!inPlayer && (card.aid > 0 || card.bvid.isNotBlank())) {
            options += "视频详情" to {
                val mark = act.library.find(card.aid, card.bvid)
                act.openVideoDetail(card.bvid, card.aid, mark?.cid ?: card.cid, card.title,
                    card.upName, mark?.resume ?: card.resumeSec)
            }
        }
        if (!inPlayer && (card.upMid.toLongOrNull() ?: 0) > 0) {
            options += "UP 主主页 · ${card.upName}" to { act.openUpSpace(card.upMid, card.upName) }
            options += "UP 主合集与系列" to { act.openUpSpace(card.upMid, card.upName, collections = true) }
        }
        if (!inPlayer && act.library.find(card.aid, card.bvid) != null)
            options += "从头播放" to { act.openVideoPlayer(card.bvid, card.aid, card.cid, card.title, card.upName, -1, true) }
        if (refresh != null) {
            fun apply(rule: String) { act.library.rule(rule, true); refresh() }
            options += "不感兴趣" to { apply("视频/${card.contentKey()}|${card.title}") }
            if (card.authorKey().isNotEmpty()) {
                options += "减少推荐这位 UP 主" to { apply("减少/${card.authorKey()}|${card.upName}") }
                options += "屏蔽这位 UP 主" to { apply("屏蔽/${card.authorKey()}|${card.upName}") }
            }
        }
    }
    if (refresh != null) options += "屏蔽关键词与推荐管理" to { ruleSettings(refresh) }
    actions(card.title, options)
    return options.isNotEmpty()
}
