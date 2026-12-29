package tv.bbll.revive.ui.adapter

/** Business identifiers survive paging, refresh, and shifts in adapter positions. */
sealed interface FeedEntryId {
    data class History(val key: String) : FeedEntryId
    data class Favorite(val folderId: Long, val resourceId: Long, val type: Int) : FeedEntryId
    data class Following(val seasonId: Long) : FeedEntryId
    data class WatchLater(val aid: Long) : FeedEntryId
}

internal class FeedRemovals {
    private val pending = mutableSetOf<FeedEntryId>()
    private val removed = mutableSetOf<FeedEntryId>()

    fun begin(id: FeedEntryId): Boolean = id !in removed && pending.add(id)

    fun finish(id: FeedEntryId, success: Boolean) {
        if (pending.remove(id) && success) removed.add(id)
    }

    // A refresh already in flight when deletion succeeds can contain the old entry.
    fun onRefreshStarted() {
        if (pending.isEmpty()) removed.clear()
    }

    fun visibleItems(items: List<MediaCardItem>): List<MediaCardItem> =
        if (removed.isEmpty()) items else items.filterNot { it.feedId in removed }
}

internal fun MutableList<MediaCardItem>.removeById(id: FeedEntryId): Int {
    val index = indexOfFirst { it.feedId == id }
    if (index >= 0) removeAt(index)
    return index
}
