package tv.bbll.revive.model

/** Stored in the app's private per-account library. No stream URLs or credentials. */
internal data class WatchEntry(
    val aid: Long = 0,
    val bvid: String = "",
    val cid: Long = 0,
    val ep: Long = 0,
    val season: Long = 0,
    val title: String = "",
    val cover: String = "",
    val owner: String = "",
    val position: Long = 0,
    val duration: Long = 0,
    val time: Long = 0,
    val room: Long = 0,
    val mid: String = "",
    val specs: List<String>? = null
) {
    val finished get() = position < 0 || (duration > 0 && position > 0 && position >= duration - minOf(5, duration / 10))
    val resume get() = if (finished) 0L else position.coerceAtLeast(0)
    val percent get() = when {
        finished -> 100
        duration <= 0 || position <= 0 -> 0
        else -> (position * 100 / duration).toInt().coerceIn(1, 99)
    }

    fun matches(aid: Long, bv: String, ep: Long = 0, season: Long = 0, cid: Long = 0): Boolean {
        if (room > 0) return false
        if (ep > 0) return ep == this.ep
        if (season > 0) return season == this.season
        return this.ep == 0L && (cid == 0L || cid == this.cid) &&
            ((aid > 0 && aid == this.aid) || (bv.isNotBlank() && bv == bvid))
    }

    fun samePart(other: WatchEntry) = if (room > 0) room == other.room
        else if (other.ep > 0) ep == other.ep
        else if (other.season > 0) season == other.season
        else cid == other.cid && matches(other.aid, other.bvid)

    val group get() = when {
        season > 0 -> "ss$season"
        ep > 0 -> "ep$ep"
        aid > 0 -> "av$aid"
        else -> bvid
    }
}

internal fun mergedProgress(local: List<WatchEntry>, incoming: List<WatchEntry>, localWrite: Boolean = false): List<WatchEntry> {
    val result = local.toMutableList()
    for (entry in incoming) {
        if (entry.ep <= 0 && entry.aid <= 0 && entry.bvid.isBlank()) continue
        val old = result.firstOrNull { it.samePart(entry) }
        if (old != null && (old.time > entry.time || (!localWrite && old.time == entry.time))) continue
        if (entry.ep == 0L && entry.cid == 0L && result.any { it.cid > 0 && it.matches(entry.aid, entry.bvid) }) continue
        result.remove(old)
        result.add(entry.copy(
            aid = entry.aid.takeIf { it > 0 } ?: old?.aid ?: 0,
            bvid = entry.bvid.ifBlank { old?.bvid.orEmpty() },
            cid = entry.cid.takeIf { it > 0 } ?: old?.cid ?: 0,
            season = old?.season?.takeIf { it > 0 } ?: entry.season,
            cover = entry.cover.ifBlank { old?.cover.orEmpty() },
            title = entry.title.ifBlank { old?.title.orEmpty() },
            duration = entry.duration.takeIf { it > 0 } ?: old?.duration ?: 0
        ))
    }
    return result.sortedByDescending { it.time }.take(240)
}
