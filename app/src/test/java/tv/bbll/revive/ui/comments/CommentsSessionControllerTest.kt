package tv.bbll.revive.ui.comments

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.network.BiliExtApi.ApiOpResult
import tv.bbll.revive.network.BiliExtApi.CommentEntry
import tv.bbll.revive.network.BiliExtApi.CommentPageResult

class CommentsSessionControllerTest {

    private fun sampleComment(rpid: Long, subCount: Int = 0, likes: Int = 10, liked: Boolean = false) =
        CommentEntry(
            rpid = rpid,
            author = "user$rpid",
            avatar = "",
            level = 5,
            isTop = false,
            ctime = 1700000000L,
            likes = likes,
            isLiked = liked,
            message = "msg $rpid",
            pictures = emptyList(),
            subReplies = emptyList(),
            subReplyCount = subCount
        )

    private inner class FakeDataSource : CommentsSessionController.CommentsDataSource {
        var mainTotalPages = 2
        var threadTotalPages = 2
        var likeOk = true
        val fetchedMain = mutableListOf<Triple<Long, Int, Int>>()
        val fetchedThread = mutableListOf<Pair<Long, Int>>()

        override suspend fun fetchComments(oid: Long, sort: Int, page: Int, replyType: Int): CommentPageResult {
            fetchedMain += Triple(oid, sort, page)
            return CommentPageResult(
                ok = true,
                totalCount = mainTotalPages * 20,
                totalPages = mainTotalPages,
                entries = listOf(sampleComment(page.toLong(), subCount = 3))
            )
        }

        override suspend fun fetchCommentThread(
            oid: Long,
            root: CommentEntry,
            page: Int,
            replyType: Int
        ): CommentPageResult {
            fetchedThread += root.rpid to page
            return CommentPageResult(
                ok = true,
                totalCount = threadTotalPages * 20,
                totalPages = threadTotalPages,
                entries = listOf(root, sampleComment(100L + page))
            )
        }

        override suspend fun toggleCommentLike(oid: Long, rpid: Long, like: Boolean, replyType: Int): ApiOpResult =
            if (likeOk) ApiOpResult(true, "ok") else ApiOpResult(false, "error")
    }

    @Test
    fun paginationRespectsLowerAndUpperBounds() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ds = FakeDataSource().apply { mainTotalPages = 2 }
        var lastPageLoaded = 0
        val controller = CommentsSessionController(
            scope = scope,
            dataSource = ds,
            oidProvider = { 42L },
            isHostAlive = { true },
            callbacks = object : CommentsSessionController.Callbacks {
                override fun onModeChanged(inThread: Boolean, sortMode: Int) {}
                override fun onLoading(inThread: Boolean, threadRoot: CommentEntry?) {}
                override fun onMainLoaded(result: CommentPageResult, page: Int, totalPages: Int) {
                    lastPageLoaded = page
                }
                override fun onThreadLoaded(root: CommentEntry, result: CommentPageResult, page: Int, totalPages: Int) {}
                override fun onError(inThread: Boolean, message: String) {}
                override fun onLikeToggled(entry: CommentEntry, position: Int, result: ApiOpResult) {}
            }
        )

        controller.resetAndLoadMain()
        assertEquals(1, lastPageLoaded)
        assertFalse(controller.prevPage())
        assertTrue(controller.nextPage())
        assertEquals(2, lastPageLoaded)
        assertFalse(controller.nextPage()) // must not exceed totalPages=2
        assertTrue(controller.prevPage())
        assertEquals(1, lastPageLoaded)

        scope.cancel()
    }

    @Test
    fun sortSwitchAndThreadNavigationWorkDeterministically() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ds = FakeDataSource().apply { mainTotalPages = 3; threadTotalPages = 2 }
        var threadLoadedPage = 0
        val controller = CommentsSessionController(
            scope = scope,
            dataSource = ds,
            oidProvider = { 99L },
            isHostAlive = { true },
            callbacks = object : CommentsSessionController.Callbacks {
                override fun onModeChanged(inThread: Boolean, sortMode: Int) {}
                override fun onLoading(inThread: Boolean, threadRoot: CommentEntry?) {}
                override fun onMainLoaded(result: CommentPageResult, page: Int, totalPages: Int) {}
                override fun onThreadLoaded(root: CommentEntry, result: CommentPageResult, page: Int, totalPages: Int) {
                    threadLoadedPage = page
                }
                override fun onError(inThread: Boolean, message: String) {}
                override fun onLikeToggled(entry: CommentEntry, position: Int, result: ApiOpResult) {}
            }
        )

        controller.resetAndLoadMain()
        controller.nextPage()
        assertEquals(2, controller.page)

        controller.selectSort(CommentsSessionController.SORT_NEW)
        assertEquals(1, controller.page)
        assertEquals(CommentsSessionController.SORT_NEW, controller.sortMode)

        val root = sampleComment(rpid = 777L, subCount = 5)
        assertTrue(controller.openThread(root))
        assertTrue(controller.isInThread)
        assertEquals(1, threadLoadedPage)
        assertTrue(controller.nextPage())
        assertEquals(2, threadLoadedPage)
        assertFalse(controller.nextPage())

        assertTrue(controller.exitThread())
        assertFalse(controller.isInThread)
        assertFalse(controller.exitThread())

        scope.cancel()
    }

    @Test
    fun toggleLikeUpdatesEntryOnlyOnSuccess() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val ds = FakeDataSource()
        val entry = sampleComment(rpid = 55L, likes = 10, liked = false)
        val controller = CommentsSessionController(
            scope = scope,
            dataSource = ds,
            oidProvider = { 10L },
            isHostAlive = { true },
            callbacks = object : CommentsSessionController.Callbacks {
                override fun onModeChanged(inThread: Boolean, sortMode: Int) {}
                override fun onLoading(inThread: Boolean, threadRoot: CommentEntry?) {}
                override fun onMainLoaded(result: CommentPageResult, page: Int, totalPages: Int) {}
                override fun onThreadLoaded(root: CommentEntry, result: CommentPageResult, page: Int, totalPages: Int) {}
                override fun onError(inThread: Boolean, message: String) {}
                override fun onLikeToggled(entry: CommentEntry, position: Int, result: ApiOpResult) {}
            }
        )

        controller.toggleLike(entry, 0)
        assertTrue(entry.isLiked)
        assertEquals(11, entry.likes)

        ds.likeOk = false
        controller.toggleLike(entry, 0)
        assertTrue(entry.isLiked)
        assertEquals(11, entry.likes)

        scope.cancel()
    }
}
