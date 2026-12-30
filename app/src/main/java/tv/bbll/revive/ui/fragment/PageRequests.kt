package tv.bbll.revive.ui.fragment

/** Only a successful first page enables scrolling. A new query invalidates older callbacks. */
internal class PageRequests {
    class Request(val page: Int, val append: Boolean)

    private var pending: Request? = null
    private var nextPage: Int? = null
    val canAppend get() = nextPage != null && pending == null

    fun reset() {
        pending = null
        nextPage = null
    }

    fun begin(append: Boolean, advanceOnRefresh: Boolean = false): Request? {
        // Recommendation refresh replaces the grid but advances the server's fresh_idx.
        if (!append) {
            if (!advanceOnRefresh) reset()
            // A deliberate change of batch takes priority over a background prefetch.
            // Reuse the uncommitted page, invalidating its previous append callback.
            else if (pending?.append == true) pending = null
        }
        if (pending != null) return null
        val page = nextPage ?: if (append) return null else 1
        return Request(page, append).also { pending = it }
    }

    fun isCurrent(request: Request) = pending === request

    fun accept(request: Request, hasMore: Boolean): Boolean {
        if (pending !== request) return false
        pending = null
        nextPage = if (hasMore) request.page + 1 else null
        return true
    }

    fun fail(request: Request): Boolean {
        if (pending !== request) return false
        pending = null
        return true
    }
}
