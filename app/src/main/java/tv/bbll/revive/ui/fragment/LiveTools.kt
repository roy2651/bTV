package tv.bbll.revive.ui.fragment

import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.koin.android.ext.android.get
import tv.bbll.revive.data.WatchLibrary
import tv.bbll.revive.data.card
import tv.bbll.revive.data.entry
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.dialog.TvDialogs

internal fun Fragment.roomOptions(item: MediaCardItem, done: () -> Unit = {}) {
    val library = get<WatchLibrary>()
    val pinned = library.list("pinned").any { it.room == item.roomId }
    val actions = mutableListOf<Pair<String, () -> Unit>>()
    actions += (if (pinned) "取消常看置顶" else "置顶到常看直播") to {
        if (pinned) library.remove("pinned", item.roomId) else library.remember("pinned", item.entry())
        notice(if (pinned) "已取消置顶" else "已置顶")
        done()
    }
    if (library.list("recent").any { it.room == item.roomId }) actions += "从最近直播移除" to {
        library.remove("recent", item.roomId)
        done()
    }
    actions(item.upName.ifBlank { item.title }, actions)
}

internal fun Fragment.reminders() {
    val library = get<WatchLibrary>()
    if (library.owner <= 0) return notice("请先登录，才能查看关注的开播状态")
    val owner = library.owner
    val enabled = library.reminders
    TvDialogs.showConfirm(requireContext(), "关注开播提醒",
        if (enabled) "关闭前台开播提醒？" else "使用 bTV 时，每两分钟检查关注列表前几页，发现新开播的 UP 主时显示提示。",
        confirmLabel = if (enabled) "关闭" else "开启") {
        if (!isResumed || owner != library.owner) return@showConfirm
        library.reminders = !enabled
        notice(if (enabled) "已关闭提醒" else "已开启前台提醒")
    }
}

internal fun Fragment.pickRooms(key: String, selected: (List<MediaCardItem>, MediaCardItem) -> Unit) {
    val library = get<WatchLibrary>()
    val owner = library.owner
    fun display(rooms: List<MediaCardItem>, next: (() -> Unit)? = null, focus: Int = -1) {
        val title = when (key) { "recent" -> "最近直播"; "pinned" -> "常看直播"; else -> "正在直播的关注" }
        val choices = rooms.map { room ->
            listOf(room.upName, room.title).filter { it.isNotEmpty() }.joinToString("  ·  ") to { selected(rooms, room) }
        }.toMutableList()
        if (next != null) choices.add("加载更多" to next)
        if (choices.isEmpty()) notice("$title · 暂无内容") else actions(title, choices, focus)
    }
    if (key != "following") return display(library.list(key).map { it.card() })
    if (owner <= 0) return notice("请先登录")
    fun fetch(page: Int, existing: List<MediaCardItem>) {
        viewLifecycleOwner.lifecycleScope.launch {
            val result = get<BiliExtApi>().followingLive(page)
            if (library.owner != owner || !isResumed) return@launch
            if (result.needsLogin) return@launch notice("请重新登录")
            if (result.error != null) return@launch notice(result.error)
            val more = result.hasMoreLiveRooms(existing.map { it.roomId }.toSet())
            val combined = (existing + result.rooms.map(MediaCardMapper::fromLiveRoom)).distinctBy { it.roomId }
            display(combined, if (more) ({ fetch(page + 1, combined) }) else null,
                existing.size.coerceAtMost(combined.lastIndex))
        }
    }
    fetch(1, emptyList())
}
