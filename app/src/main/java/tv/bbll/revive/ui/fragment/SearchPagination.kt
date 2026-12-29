package tv.bbll.revive.ui.fragment

/** Only a successful first page enables scrolling. A new query invalidates older callbacks. */
internal class SearchPagination {
    class Request(val page: Int)

    private var pending: Request? = null
    private var nextPage: Int? = null

    fun reset() {
        pending = null
        nextPage = null
    }

    fun begin(append: Boolean): Request? {
        if (!append) reset()
        if (pending != null) return null
        val page = if (append) nextPage ?: return null else 1
        return Request(page).also { pending = it }
    }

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
