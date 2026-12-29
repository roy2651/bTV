package tv.bbll.revive.ui.fragment.dynamic

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.bbll.revive.AppState
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.FollowingResponse
import tv.bbll.revive.ui.fragment.DynamicFragment.UpEntry
import tv.bbll.revive.util.UpLatestPubCache
import tv.bbll.revive.util.UpListSorter

/**
 * Coordinates the 4 followed-UP sorting strategies (update time with 3-phase cache backfill,
 * frequent/default, follow time, and alphabetical/pinyin name) for [tv.bbll.revive.ui.fragment.DynamicFragment].
 */
class DynamicUpListLoader(
    private val scopeProvider: () -> CoroutineScope,
    private val networkManager: NetworkManager,
    private val biliExtApi: BiliExtApi,
    private val appState: AppState,
    private val appPrefs: AppPreferences,
    private val upLatestPubCache: UpLatestPubCache,
    private val isHostAlive: () -> Boolean,
    private val selectedUidProvider: () -> String?,
    private val onSubmitList: (items: List<UpEntry>, keepSelectedUid: String?) -> Unit,
    private val onAppendItems: (moreItems: List<UpEntry>) -> Unit,
    private val onFocusFirstUpIfPending: (hasUps: Boolean) -> Unit
) {

    private val loadedUpUids = linkedSetOf<String>()
    private var followingPage = 1
    private var followingHasMore = false
    private var followingLoading = false
    private var followingLoadGeneration = 0

    fun containsUid(uid: String): Boolean = uid in loadedUpUids

    fun removeLoadedUid(uid: String) {
        loadedUpUids.remove(uid)
    }

    fun canLoadMore(): Boolean = !followingLoading && followingHasMore

    fun loadAll() {
        val gen = ++followingLoadGeneration
        loadedUpUids.clear()
        followingPage = 1
        followingLoading = false
        followingHasMore = appState.userMid > 0L

        when (appPrefs.upListSortOrder) {
            AppPreferences.UP_LIST_SORT_DEFAULT -> loadDefault(gen)
            AppPreferences.UP_LIST_SORT_FOLLOW_TIME -> loadByFollowTime(gen)
            AppPreferences.UP_LIST_SORT_NAME -> loadByName(gen)
            else -> loadByUpdateTime(gen)
        }
    }

    fun loadNextFollowingPage(gen: Int = followingLoadGeneration) {
        if (followingLoading || !followingHasMore || gen != followingLoadGeneration) return
        val myMid = appState.userMid
        if (myMid <= 0L) {
            followingHasMore = false
            return
        }
        followingLoading = true
        val pageToFetch = followingPage
        scopeProvider().launch {
            val res = biliExtApi.fetchFollowings(vmid = myMid, page = pageToFetch, pageSize = 50)
            if (!isHostAlive() || gen != followingLoadGeneration) {
                followingLoading = false
                return@launch
            }
            followingLoading = false
            if (!res.ok) {
                followingHasMore = false
                onFocusFirstUpIfPending(loadedUpUids.isNotEmpty())
                return@launch
            }
            followingPage = pageToFetch + 1
            followingHasMore = res.hasMore
            val appended = mutableListOf<UpEntry>()
            for (entry in res.entries) {
                val uidStr = entry.mid.toString()
                if (loadedUpUids.add(uidStr)) {
                    appended.add(UpEntry(uidStr, entry.uname, entry.face))
                }
            }
            if (appended.isNotEmpty()) {
                onAppendItems(appended)
                onFocusFirstUpIfPending(true)
            } else if (followingHasMore) {
                loadNextFollowingPage(gen)
            } else {
                onFocusFirstUpIfPending(loadedUpUids.isNotEmpty())
            }
        }
    }

    private fun loadDefault(gen: Int) {
        networkManager.getFollowing(object : NetResultCallback<BaseResponse<FollowingResponse>> {
            override fun onResponse(response: BaseResponse<FollowingResponse>?) {
                if (!isHostAlive() || gen != followingLoadGeneration) return
                val list = mutableListOf(UpEntry(null, ALL_UPLOADS_LABEL, null))
                response?.data?.items.orEmpty().forEach { wrapper ->
                    val info = wrapper.user_profile?.info ?: return@forEach
                    val uid = info.uid
                    val name = info.uname
                    if (!uid.isNullOrEmpty() && !name.isNullOrEmpty() && loadedUpUids.add(uid)) {
                        list.add(UpEntry(uid, name, info.face))
                    }
                }
                onSubmitList(list, selectedUidProvider())
                if (list.size > 1) {
                    onFocusFirstUpIfPending(true)
                }
                loadNextFollowingPage(gen)
            }

            override fun onFailure(th: Throwable?) {
                if (!isHostAlive() || gen != followingLoadGeneration) return
                loadNextFollowingPage(gen)
            }
        })
    }

    private fun loadByFollowTime(gen: Int) {
        onSubmitList(listOf(UpEntry(null, ALL_UPLOADS_LABEL, null)), selectedUidProvider())
        loadNextFollowingPage(gen)
    }

    private fun loadByUpdateTime(gen: Int) {
        followingHasMore = false
        followingLoading = true
        onSubmitList(listOf(UpEntry(null, ALL_UPLOADS_LABEL, null)), selectedUidProvider())
        scopeProvider().launch {
            withContext(Dispatchers.IO) { upLatestPubCache.loadIfNeeded() }
            if (!isHostAlive() || gen != followingLoadGeneration) {
                followingLoading = false
                return@launch
            }

            // Phase 1: Scan recent video dynamic feed pages to get fresh upload timestamps for active UPs.
            val recentRaw = mutableListOf<UpListSorter.SortableUp>()
            val seenInFeed = HashSet<String>()
            var feedPage = 1
            var feedOffset: Long? = null
            var feedHasMore = true
            var didInitialSubmit = false

            while (feedHasMore && feedPage <= MAX_UPDATE_FEED_PAGES) {
                val res = biliExtApi.fetchDynamicVideoFeedUps(page = feedPage, offset = feedOffset)
                if (!isHostAlive() || gen != followingLoadGeneration) {
                    followingLoading = false
                    return@launch
                }
                if (!res.ok) break
                for (entry in res.entries) {
                    val uidStr = entry.mid.toString()
                    seenInFeed.add(uidStr)
                    if (entry.latestPubTime > 0L) {
                        upLatestPubCache.putIfNewer(uidStr, entry.latestPubTime)
                    }
                    recentRaw.add(
                        UpListSorter.SortableUp(
                            uid = uidStr,
                            name = entry.uname,
                            avatarUrl = entry.face,
                            latestUpdateSec = entry.latestPubTime
                        )
                    )
                }
                if (!didInitialSubmit && seenInFeed.size >= MIN_INITIAL_UP_DISPLAY_COUNT) {
                    didInitialSubmit = true
                    submitSortedUps(UpListSorter.mergeAndSortByUpdateTime(recentRaw))
                }
                feedHasMore = res.hasMore && res.offset > 0L
                feedOffset = res.offset
                feedPage++
            }

            if (!isHostAlive() || gen != followingLoadGeneration) {
                followingLoading = false
                return@launch
            }

            // Phase 2: Load all followed UPs for global update-time sorting.
            val allFollowings = fetchAllFollowings(gen) ?: return@launch
            followingLoading = false

            val globalSorted = UpListSorter.sortAllByUpdateTime(
                recentUps = recentRaw,
                followedUps = allFollowings,
                knownUpdateSecByUid = upLatestPubCache.snapshotTimestamps()
            )
            submitSortedUps(globalSorted)
            withContext(Dispatchers.IO) { upLatestPubCache.flush() }

            // Phase 3: Gently backfill exact latest upload timestamps for inactive UPs.
            val nowMs = System.currentTimeMillis()
            val toBackfill = allFollowings.filter { up ->
                up.uid !in seenInFeed && !upLatestPubCache.isFresh(up.uid, nowMs)
            }
            if (toBackfill.isEmpty()) return@launch

            var consecutiveFailures = 0
            var updatedSinceLastApply = 0
            for (up in toBackfill) {
                if (!isHostAlive() || gen != followingLoadGeneration) return@launch
                val midLong = up.uid.toLongOrNull() ?: continue
                val res = biliExtApi.fetchUserVideos(mid = midLong, page = 1, pageSize = 1)
                if (!isHostAlive() || gen != followingLoadGeneration) return@launch
                if (res.ok) {
                    consecutiveFailures = 0
                    val latestSec = res.entries.firstOrNull()?.createdSec ?: 0L
                    upLatestPubCache.put(up.uid, latestSec)
                    updatedSinceLastApply++
                    if (updatedSinceLastApply >= BACKFILL_BATCH_APPLY_SIZE) {
                        updatedSinceLastApply = 0
                        submitSortedUps(
                            UpListSorter.sortAllByUpdateTime(
                                recentUps = recentRaw,
                                followedUps = allFollowings,
                                knownUpdateSecByUid = upLatestPubCache.snapshotTimestamps()
                            )
                        )
                        withContext(Dispatchers.IO) { upLatestPubCache.flush() }
                    }
                } else {
                    consecutiveFailures++
                    if (consecutiveFailures >= MAX_BACKFILL_CONSECUTIVE_FAILURES) break
                }
                delay(BACKFILL_REQUEST_DELAY_MS)
            }

            if (updatedSinceLastApply > 0 && isHostAlive() && gen == followingLoadGeneration) {
                submitSortedUps(
                    UpListSorter.sortAllByUpdateTime(
                        recentUps = recentRaw,
                        followedUps = allFollowings,
                        knownUpdateSecByUid = upLatestPubCache.snapshotTimestamps()
                    )
                )
                withContext(Dispatchers.IO) { upLatestPubCache.flush() }
            }
        }
    }

    private fun loadByName(gen: Int) {
        followingHasMore = false
        onSubmitList(listOf(UpEntry(null, ALL_UPLOADS_LABEL, null)), selectedUidProvider())
        if (appState.userMid <= 0L) {
            onFocusFirstUpIfPending(false)
            return
        }
        followingLoading = true
        scopeProvider().launch {
            val allFollowings = fetchAllFollowings(gen) ?: return@launch
            followingLoading = false
            val sorted = UpListSorter.sortByName(allFollowings)
            submitSortedUps(sorted)
            onFocusFirstUpIfPending(sorted.isNotEmpty())
        }
    }

    private suspend fun fetchAllFollowings(gen: Int): List<UpListSorter.SortableUp>? {
        val myMid = appState.userMid
        if (myMid <= 0L) return emptyList()
        val allFollowings = mutableListOf<UpListSorter.SortableUp>()
        var page = 1
        var more = true
        while (more && page <= MAX_FOLLOWING_PAGES) {
            val res = biliExtApi.fetchFollowings(vmid = myMid, page = page, pageSize = 50)
            if (!isHostAlive() || gen != followingLoadGeneration) {
                followingLoading = false
                return null
            }
            if (!res.ok) break
            for (entry in res.entries) {
                allFollowings.add(
                    UpListSorter.SortableUp(
                        uid = entry.mid.toString(),
                        name = entry.uname,
                        avatarUrl = entry.face,
                        followTimeSec = entry.mtime
                    )
                )
            }
            more = res.hasMore
            page++
        }
        if (!isHostAlive() || gen != followingLoadGeneration) {
            followingLoading = false
            return null
        }
        return allFollowings
    }

    private fun submitSortedUps(sorted: List<UpListSorter.SortableUp>) {
        loadedUpUids.clear()
        val list = ArrayList<UpEntry>(sorted.size + 1)
        list.add(UpEntry(null, ALL_UPLOADS_LABEL, null))
        for (up in sorted) {
            if (loadedUpUids.add(up.uid)) {
                list.add(UpEntry(up.uid, up.name, up.avatarUrl))
            }
        }
        onSubmitList(list, selectedUidProvider())
        if (list.size > 1) {
            onFocusFirstUpIfPending(true)
        }
    }

    companion object {
        const val ALL_UPLOADS_LABEL = "全部投稿"
        private const val MAX_UPDATE_FEED_PAGES = 15
        private const val MIN_INITIAL_UP_DISPLAY_COUNT = 20
        private const val MAX_FOLLOWING_PAGES = 60
        private const val BACKFILL_BATCH_APPLY_SIZE = 5
        private const val BACKFILL_REQUEST_DELAY_MS = 120L
        private const val MAX_BACKFILL_CONSECUTIVE_FAILURES = 3
    }
}
