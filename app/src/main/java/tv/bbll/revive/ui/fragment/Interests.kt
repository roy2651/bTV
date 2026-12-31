package tv.bbll.revive.ui.fragment

import tv.bbll.revive.data.WatchLibrary
import tv.bbll.revive.model.WatchEntry
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.dialog.TvDialogs

internal object Interests {
    val zones = listOf(
        "全站" to 0,
        "动画" to 1,
        "音乐" to 3,
        "舞蹈" to 129,
        "游戏" to 4,
        "知识" to 36,
        "科技" to 188,
        "运动" to 234,
        "汽车" to 223,
        "生活" to 160,
        "美食" to 211,
        "动物圈" to 217,
        "鬼畜" to 119,
        "时尚" to 155,
        "娱乐" to 5,
        "影视" to 181
    )
    val defaults = listOf(188, 36, 211, 3)

    fun matches(id: Int, category: String?, subcategory: String?): Boolean {
        val name = zones.firstOrNull { it.second == id }?.first ?: return false
        val labels = listOfNotNull(category, subcategory)
        val keywords = when (id) {
            188 -> listOf("科技", "数码", "软件", "计算机", "极客", "硬件")
            36 -> listOf("知识", "科普", "教育", "人文", "科学")
            181 -> listOf("影视", "电影", "剧集")
            217 -> listOf("动物", "宠物")
            234 -> listOf("体育", "运动", "健身")
            3 -> listOf("音乐", "演奏", "翻唱")
            else -> listOf(name)
        }
        return labels.any { label -> keywords.any { it in label } }
    }

    fun pinned(raw: String?) = raw?.split(',')?.mapNotNull { it.toIntOrNull() }
        ?.filter { id -> id != 0 && zones.any { it.second == id } }?.distinct()?.ifEmpty { defaults } ?: defaults

    // A multi-part video counts once. Equal scores preserve recency.
    fun authors(history: List<WatchEntry>, rules: Set<String>): List<WatchEntry> {
        val blocked = rules.map { it.substringBefore('|') }.toSet()
        return history.asSequence().filter { it.ep == 0L && it.season == 0L && it.room == 0L &&
            (it.mid.toLongOrNull() ?: 0) > 0 && it.owner.isNotBlank() &&
            "屏蔽/${it.mid}" !in blocked && "屏蔽/${it.owner}" !in blocked }
            .distinctBy { it.group }.take(80).groupBy { it.mid }.values
            .sortedByDescending { it.size }.take(12).map { it.first() }
    }
}

internal class InterestStrip(
    private val fragment: VideoFeedFragment, private val strip: FeedStrip,
    private val library: WatchLibrary, private val reload: () -> Unit
) {
    private val owner = library.owner
    private val zones get() = Interests.pinned(library.homeZones)
    var author: WatchEntry? = null
        private set
    var zone = zones.first()
        private set

    fun show() {
        val categories = zones
        val selected = author
        val options = mutableListOf<Pair<String, () -> Unit>>()
        options += (selected?.let { "UP · ${it.owner}" } ?: "常看 UP 主") to { chooseAuthor() }
        if (selected != null) options += "合集与系列" to {
            (fragment.activity as? MainActivity)?.openUpSpace(selected.mid, selected.owner, collections = true)
        }
        val index = if (selected == null) options.size + categories.indexOf(zone) else 0
        options += categories.map { id ->
            Interests.zones.first { it.second == id }.first to { activate(id) }
        }
        options += "管理分区" to { manage() }
        strip.show("", options, index)
    }

    private fun activate(id: Int, up: WatchEntry? = null) {
        if (owner != library.owner || !fragment.isResumed) return
        zone = id
        author = up
        show()
        reload()
    }

    private fun chooseAuthor() {
        val recent = Interests.authors(library.history(), library.rules())
        if (recent.isEmpty()) return fragment.notice("观看 UP 主视频后，这里会显示常看的 UP 主")
        fragment.actions("常看 UP 主 · 选择后查看最新投稿", recent.map { up ->
            up.owner to { activate(zone, up) }
        }, recent.indexOfFirst { it.mid == author?.mid })
    }

    private fun manage() {
        val selected = zones
        val all = Interests.zones.drop(1)
        val labels = all.map { (name, id) -> if (id in selected) "✓  $name" else "＋  $name" }
        TvDialogs.showOptionList(fragment.requireContext(), "首页兴趣分区 · 确定添加或移除",
            labels + "恢复默认分区", -1) { index ->
            if (owner != library.owner || !fragment.isResumed) return@showOptionList
            val id = all.getOrNull(index)?.second
            val next = when {
                id == null -> Interests.defaults
                id !in selected -> listOf(id) + selected
                selected.size == 1 -> return@showOptionList fragment.notice("请至少保留一个分区")
                else -> selected - id
            }
            library.homeZones = next.joinToString(",")
            activate(next.first())
        }
    }
}
