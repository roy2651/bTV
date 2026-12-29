package tv.bbll.revive.ui.fragment.dynamic

/** Each refresh replaces the active request, even when the user selects the same UP again. */
internal class DynamicFeedRequests {
    class Request(val uid: String?, val page: Int, val offset: Long?) {
        val append get() = page > 1
    }

    private var active: Request? = null
    private var nextPage = 1
    private var nextOffset: Long? = null
    private var hasMore = false

    fun start(uid: String?, append: Boolean): Request? {
        if (append) {
            if (active != null || !hasMore) return null
        } else {
            nextPage = 1
            nextOffset = null
            hasMore = false
        }
        return Request(uid, nextPage, nextOffset).also { active = it }
    }

    fun isCurrent(request: Request) = active === request

    fun complete(request: Request, more: Boolean, offset: Long? = null): Boolean {
        if (!isCurrent(request)) return false
        nextPage = request.page + 1
        nextOffset = offset?.takeIf { it > 0 }
        hasMore = more
        active = null
        return true
    }

    fun fail(request: Request): Boolean {
        if (!isCurrent(request)) return false
        active = null
        return true
    }

    fun invalidate() {
        active = null
        hasMore = false
    }
}
