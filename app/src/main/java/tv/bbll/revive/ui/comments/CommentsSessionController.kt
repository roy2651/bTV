package tv.bbll.revive.ui.comments

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.BiliExtApi.ApiOpResult
import tv.bbll.revive.network.BiliExtApi.CommentEntry
import tv.bbll.revive.network.BiliExtApi.CommentPageResult

/**
 * Shared pagination, sort, sub-reply thread navigation, and like-toggle state machine
 * used by both [tv.bbll.revive.ui.player.PlayerCommentsController] and
 * [tv.bbll.revive.ui.dialog.DynamicCommentsDialog].
 *
 * Pure-JVM testable via [CommentsDataSource].
 */
class CommentsSessionController(
    private val scope: CoroutineScope,
    private val dataSource: CommentsDataSource,
    private val oidProvider: () -> Long,
    private val replyType: Int = 1,
    private val isHostAlive: () -> Boolean,
    private val callbacks: Callbacks
) {

    interface CommentsDataSource {
        suspend fun fetchComments(oid: Long, sort: Int, page: Int, replyType: Int): CommentPageResult
        suspend fun fetchCommentThread(oid: Long, root: CommentEntry, page: Int, replyType: Int): CommentPageResult
        suspend fun toggleCommentLike(oid: Long, rpid: Long, like: Boolean, replyType: Int): ApiOpResult
    }

    interface Callbacks {
        fun onModeChanged(inThread: Boolean, sortMode: Int)
        fun onLoading(inThread: Boolean, threadRoot: CommentEntry?)
        fun onInvalidOid() {}
        fun onMainLoaded(result: CommentPageResult, page: Int, totalPages: Int)
        fun onThreadLoaded(root: CommentEntry, result: CommentPageResult, page: Int, totalPages: Int)
        fun onError(inThread: Boolean, message: String)
        fun onLikeToggled(entry: CommentEntry, position: Int, result: ApiOpResult)
    }

    var sortMode: Int = SORT_HOT
        private set
    var page: Int = 1
        private set
    var totalPages: Int = 1
        private set
    var activeThreadRoot: CommentEntry? = null
        private set
    var threadPage: Int = 1
        private set
    var threadTotalPages: Int = 1
        private set

    private var loadJob: Job? = null

    val isInThread: Boolean
        get() = activeThreadRoot != null

    fun resetAndLoadMain() {
        activeThreadRoot = null
        page = 1
        totalPages = 1
        callbacks.onModeChanged(inThread = false, sortMode = sortMode)
        loadMainComments()
    }

    fun selectSort(newSort: Int) {
        activeThreadRoot = null
        sortMode = newSort
        page = 1
        totalPages = 1
        callbacks.onModeChanged(inThread = false, sortMode = sortMode)
        loadMainComments()
    }

    fun openThread(root: CommentEntry): Boolean {
        if (activeThreadRoot != null || root.subReplyCount <= 0 || root.rpid <= 0L) {
            return false
        }
        activeThreadRoot = root
        threadPage = 1
        threadTotalPages = 1
        callbacks.onModeChanged(inThread = true, sortMode = sortMode)
        loadThreadComments(root)
        return true
    }

    fun exitThread(): Boolean {
        if (activeThreadRoot == null) return false
        activeThreadRoot = null
        callbacks.onModeChanged(inThread = false, sortMode = sortMode)
        loadMainComments()
        return true
    }

    fun prevPage(): Boolean {
        val root = activeThreadRoot
        return if (root != null) {
            if (threadPage > 1) {
                threadPage--
                loadThreadComments(root)
                true
            } else {
                false
            }
        } else {
            if (page > 1) {
                page--
                loadMainComments()
                true
            } else {
                false
            }
        }
    }

    fun nextPage(): Boolean {
        val root = activeThreadRoot
        return if (root != null) {
            if (threadPage < threadTotalPages) {
                threadPage++
                loadThreadComments(root)
                true
            } else {
                false
            }
        } else {
            if (page < totalPages) {
                page++
                loadMainComments()
                true
            } else {
                false
            }
        }
    }

    fun loadMainComments() {
        val oid = oidProvider()
        if (oid <= 0L) {
            callbacks.onInvalidOid()
            return
        }
        callbacks.onLoading(inThread = false, threadRoot = null)
        val requestedPage = page
        val requestedSort = sortMode
        loadJob?.cancel()
        loadJob = scope.launch {
            val res = dataSource.fetchComments(oid, requestedSort, requestedPage, replyType)
            if (!isHostAlive() || activeThreadRoot != null) return@launch
            if (!res.ok) {
                callbacks.onError(inThread = false, message = res.errorMessage)
                return@launch
            }
            totalPages = res.totalPages.coerceAtLeast(1)
            callbacks.onMainLoaded(res, requestedPage, totalPages)
        }
    }

    fun loadThreadComments(root: CommentEntry) {
        val oid = oidProvider()
        if (oid <= 0L) {
            callbacks.onInvalidOid()
            return
        }
        callbacks.onLoading(inThread = true, threadRoot = root)
        val requestedPage = threadPage
        loadJob?.cancel()
        loadJob = scope.launch {
            val res = dataSource.fetchCommentThread(oid, root, requestedPage, replyType)
            if (!isHostAlive() || activeThreadRoot?.rpid != root.rpid) return@launch
            if (!res.ok) {
                callbacks.onError(inThread = true, message = res.errorMessage)
                return@launch
            }
            threadTotalPages = res.totalPages.coerceAtLeast(1)
            callbacks.onThreadLoaded(root, res, requestedPage, threadTotalPages)
        }
    }

    fun toggleLike(entry: CommentEntry, position: Int) {
        val oid = oidProvider()
        if (entry.rpid <= 0L || oid <= 0L) return
        val targetLike = !entry.isLiked
        scope.launch {
            val res = dataSource.toggleCommentLike(oid, entry.rpid, targetLike, replyType)
            if (!isHostAlive()) return@launch
            if (res.ok) {
                entry.isLiked = targetLike
                entry.likes = (entry.likes + if (targetLike) 1 else -1).coerceAtLeast(0)
            }
            callbacks.onLikeToggled(entry, position, res)
        }
    }

    fun cancel() {
        loadJob?.cancel()
        loadJob = null
    }

    companion object {
        const val SORT_HOT = 2
        const val SORT_NEW = 0

        fun fromBiliExtApi(api: BiliExtApi): CommentsDataSource = object : CommentsDataSource {
            override suspend fun fetchComments(oid: Long, sort: Int, page: Int, replyType: Int): CommentPageResult =
                api.fetchComments(oid, sort, page, replyType)

            override suspend fun fetchCommentThread(
                oid: Long,
                root: CommentEntry,
                page: Int,
                replyType: Int
            ): CommentPageResult = api.fetchCommentThread(oid, root, page, replyType)

            override suspend fun toggleCommentLike(
                oid: Long,
                rpid: Long,
                like: Boolean,
                replyType: Int
            ): ApiOpResult = api.toggleCommentLike(oid, rpid, like, replyType)
        }
    }
}
