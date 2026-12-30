package tv.bbll.revive.network

import com.google.gson.JsonParser
import tv.bbll.revive.model.live.LiveRoomItem
import tv.bbll.revive.network.GsonExt.optArr
import tv.bbll.revive.network.GsonExt.optInt
import tv.bbll.revive.network.GsonExt.optLong
import tv.bbll.revive.network.GsonExt.optObj
import tv.bbll.revive.network.GsonExt.optStr

internal data class FollowingLivePage(
    val rooms: List<LiveRoomItem> = emptyList(),
    val hasMore: Boolean = false,
    val error: String? = null,
    val needsLogin: Boolean = false,
    val liveCount: Int? = null
) {
    // Some responses count every followed room, including hundreds of offline hosts.
    fun hasMoreLiveRooms(seen: Set<Long>): Boolean {
        if (!hasMore) return false
        val limit = liveCount ?: return true
        return seen.size + rooms.count { it.roomid !in seen } < limit
    }
}

internal object FollowingLive {
    const val PAGE_SIZE = 20
    private const val MAX_AUTO_PAGES = 3

    // Bound work per action when live_count is missing or stale. The next user action
    // resumes at the first unrequested page instead of replaying the same empty pages.
    fun canAutoAdvance(first: Int, current: Int) = current - first + 1 < MAX_AUTO_PAGES

    fun parse(body: String, page: Int): FollowingLivePage {
        val root = JsonParser.parseString(body).asJsonObject
        val code = root.optInt("code", -1)
        if (code == -101) return FollowingLivePage(needsLogin = true)
        val data = root.optObj("data")
        if (code != 0 || data == null) return FollowingLivePage(error = "关注直播加载失败")
        val liveCount = data.optInt("live_count", data.optInt("liveCount", -1)).takeIf { it >= 0 }
        val raw = data.optArr("rooms") ?: data.optArr("list")
            ?: return if (liveCount == 0 || data.optInt("count", -1) == 0) FollowingLivePage()
            else FollowingLivePage(error = "关注直播数据暂不可用")
        val rooms = raw.mapNotNull { entry ->
            if (!entry.isJsonObject) return@mapNotNull null
            val room = entry.asJsonObject
            val id = room.optLong("roomid", room.optLong("room_id"))
            if (id <= 0 || room.optInt("live_status", room.optInt("liveStatus")) != 1) return@mapNotNull null
            LiveRoomItem().apply {
                roomid = id
                uid = room.optStr("uid")
                uname = room.optStr("uname")
                title = room.optStr("title").ifBlank { uname }
                cover = room.optStr("cover").ifBlank { room.optStr("keyframe") }.ifBlank { room.optStr("face") }
                area_v2_name = room.optStr("area_v2_name").ifBlank { room.optStr("area_name") }.ifBlank { "直播中" }
                online = room.optLong("online")
            }
        }.distinctBy { it.roomid }
        val pages = data.optInt("total_page", data.optInt("totalPage"))
        val count = data.optInt("count", -1)
        val size = data.optInt("page_size", data.optInt("pageSize")).takeIf { it > 0 } ?: PAGE_SIZE
        val more = raw.size() > 0 && when (data.optStr("has_more")) {
            "1", "true" -> true
            "0", "false" -> false
            else -> when {
                pages > 0 -> page < pages
                count >= 0 -> page.toLong() * size < count
                else -> raw.size() >= size
            }
        }
        return FollowingLivePage(rooms, more, liveCount = liveCount)
    }
}
