package tv.bbll.revive.network

import com.google.gson.JsonParser
import tv.bbll.revive.network.GsonExt.optObj
import tv.bbll.revive.network.GsonExt.optArr
import tv.bbll.revive.network.GsonExt.optStr
import tv.bbll.revive.network.GsonExt.optInt
import tv.bbll.revive.network.GsonExt.optLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume

/**
 * Coroutine-based OkHttp API facade unifying all secondary endpoints that previously used
 * ad-hoc raw Threads and HttpURLConnection calls. Shares NetworkManager's OkHttpClient and CookieJar.
 */
class BiliExtApi(private val networkManager: NetworkManager) {

    data class ApiOpResult(val ok: Boolean, val message: String)

    data class CommentEntry(
        val rpid: Long,
        val author: String,
        val avatar: String,
        val level: Int,
        val isTop: Boolean,
        val ctime: Long,
        var likes: Int,
        var isLiked: Boolean = false,
        val message: String,
        val pictures: List<String>,
        val subReplies: List<Pair<String, String>>,
        val subReplyCount: Int,
        val mid: Long = 0L,
        val isUpper: Boolean = false
    )

    data class CommentPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val totalCount: Int = 0,
        val totalPages: Int = 1,
        val entries: List<CommentEntry> = emptyList()
    )

    data class LiveHistoryDm(val uid: String, val timeline: String, val text: String)

    data class SubtitleCue(val fromMs: Long, val toMs: Long, val content: String)

    data class FollowerEntry(
        val mid: Long,
        val uname: String,
        val face: String,
        val sign: String,
        val attribute: Int,
        val mtime: Long,
        val level: Int = -1
    ) {
        val isMutualFollow: Boolean get() = attribute == 6
        val isFollowing: Boolean get() = attribute == 2 || attribute == 6
    }

    data class FollowersPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val total: Int = 0,
        val hasMore: Boolean = false,
        val entries: List<FollowerEntry> = emptyList()
    )

    data class RecentDynamicUpEntry(
        val mid: Long,
        val uname: String,
        val face: String,
        val latestPubTime: Long
    )

    data class DynamicVideoFeedUpsResult(
        val ok: Boolean,
        val hasMore: Boolean = false,
        val offset: Long = 0L,
        val entries: List<RecentDynamicUpEntry> = emptyList()
    )

    data class UserCardInfo(
        val mid: Long,
        val name: String = "",
        val face: String = "",
        val sign: String = "",
        val level: Int = -1,
        val vipLabel: String = "",
        val following: Long = -1L,
        val follower: Long = -1L,
        val archiveCount: Int = -1
    )

    data class SpaceDynamicVideo(
        val bvid: String,
        val aid: Long,
        val title: String,
        val cover: String,
        val durationText: String,
        val playText: String,
        val danmakuText: String
    )

    data class SpaceDynamicEntry(
        val id: String,
        val type: String,
        val authorName: String,
        val pubTime: String,
        val pubAction: String,
        val text: String,
        val video: SpaceDynamicVideo? = null,
        val images: List<String> = emptyList(),
        val origAuthorName: String = "",
        val origSummary: String = "",
        val origVideo: SpaceDynamicVideo? = null,
        val origImages: List<String> = emptyList(),
        val commentId: Long = 0L,
        val commentType: Int = 17,
        var likeCount: Int = 0,
        var isLiked: Boolean = false,
        val commentCount: Int = 0,
        val forwardCount: Int = 0
    )

    data class SpaceDynamicPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val hasMore: Boolean = false,
        val nextOffset: String = "",
        val entries: List<SpaceDynamicEntry> = emptyList()
    )

    data class CollectionEntry(
        val id: Long,
        val isSeason: Boolean, // true = 合集 (season), false = 系列 (series)
        val title: String,
        val cover: String,
        val description: String,
        val total: Int
    )

    data class CollectionsPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val hasMore: Boolean = false,
        val entries: List<CollectionEntry> = emptyList()
    )

    data class CollectionVideoEntry(
        val bvid: String,
        val aid: Long,
        val title: String,
        val cover: String,
        val durationSec: Long,
        val viewCount: Long,
        val pubDate: Long
    )

    data class CollectionVideosPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val total: Int = 0,
        val hasMore: Boolean = false,
        val entries: List<CollectionVideoEntry> = emptyList()
    )

    data class UserVideoEntry(
        val bvid: String,
        val aid: Long,
        val title: String,
        val cover: String,
        val author: String,
        val playCount: Long,
        val danmakuCount: Long,
        val durationText: String,
        val createdSec: Long
    )

    data class UserVideosPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val total: Int = 0,
        val hasMore: Boolean = false,
        val entries: List<UserVideoEntry> = emptyList()
    )

    private val client get() = networkManager.httpClient

    suspend fun ensureBuvidCookies(): String = withContext(Dispatchers.IO) {
        val sessionClient = client
        val existing = networkManager.getCookieValue("buvid3")
        if (existing.isNotEmpty()) return@withContext existing
        try {
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/frontend/finger/spi")
                .build()
            sessionClient.newCall(req).execute().use { resp ->
                val (b3, b4) = BiliExtParsers.parseBuvidFingerResponse(resp.body?.string().orEmpty())
                val toSave = mutableListOf<Cookie>()
                if (b3.isNotEmpty()) {
                    toSave += Cookie.Builder().name("buvid3").value(b3).domain("bilibili.com").path("/").build()
                }
                if (b4.isNotEmpty()) {
                    toSave += Cookie.Builder().name("buvid4").value(b4).domain("bilibili.com").path("/").build()
                }
                if (toSave.isNotEmpty()) {
                    networkManager.saveDeviceCookies(sessionClient, toSave)
                }
                b3
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
    }

    private fun buildWbiUrl(baseUrl: String, params: Map<String, String>): String {
        val signed = networkManager.signWbiParams(params)
        val urlBuilder = baseUrl.toHttpUrl().newBuilder()
        signed.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        return urlBuilder.build().toString()
    }

    private suspend inline fun <T> executeGet(
        url: String,
        referer: String? = null,
        crossinline onHttpError: (Int) -> T,
        crossinline onException: (Exception) -> T,
        crossinline onSuccess: (String) -> T
    ): T = withContext(Dispatchers.IO) {
        try {
            val reqBuilder = Request.Builder().url(url)
            if (!referer.isNullOrEmpty()) reqBuilder.header("Referer", referer)
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    onHttpError(resp.code)
                } else {
                    onSuccess(resp.body?.string().orEmpty())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onException(e)
        }
    }

    suspend fun fetchSearchSuggestions(term: String): List<String> {
        val url = "https://s.search.bilibili.com/main/suggest".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .addQueryParameter("main_ver", "v1")
            .addQueryParameter("highlight", "")
            .build()
            .toString()
        return executeGet(
            url = url,
            referer = "https://search.bilibili.com/",
            onHttpError = { emptyList() },
            onException = { emptyList() },
            onSuccess = { BiliExtParsers.parseSearchSuggestionsResponse(it) }
        )
    }

    internal suspend fun followingLive(page: Int): FollowingLivePage = suspendCancellableCoroutine { pending ->
        val endpoint = "https://api.live.bilibili.com/xlive/web-ucenter/v1/xfetter/GetWebList"
        val request = Request.Builder()
            .url("$endpoint?page=$page&page_size=${FollowingLive.PAGE_SIZE}")
            .header("Referer", "https://live.bilibili.com/")
            .build()
        // Bind the request to this account before dispatch and stop it when the view is destroyed.
        val call = client.newCall(request)
        pending.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                pending.resume(FollowingLivePage(error = "关注直播加载失败，请检查网络"))
            }

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use {
                        when {
                            it.code == 401 -> FollowingLivePage(needsLogin = true)
                            !it.isSuccessful -> FollowingLivePage(error = "关注直播加载失败（HTTP ${it.code}）")
                            else -> FollowingLive.parse(it.body?.string().orEmpty(), page)
                        }
                    }
                } catch (_: Exception) {
                    FollowingLivePage(error = "关注直播数据暂不可用")
                }
                pending.resume(result)
            }
        })
    }

    internal suspend fun resolveLive(roomId: Long, quality: Int, explicitQuality: Boolean = false): LivePlayback {
        val host = "https://api.live.bilibili.com"
        val playback = executeGet(
            url = "$host/xlive/web-room/v2/index/getRoomPlayInfo?room_id=$roomId" +
                "&protocol=0,1&format=0,1,2&codec=0,1&qn=$quality&platform=web&ptype=8",
            referer = "https://live.bilibili.com/$roomId",
            onHttpError = { LivePlayback(roomId, message = "获取直播地址失败（HTTP $it）", canTryLegacy = it == 404, retryable = it == 408 || it >= 500) },
            onException = { LivePlayback(roomId, message = "直播连接失败，请检查网络", retryable = true) },
            onSuccess = { LivePlaybackParser.parse(it, roomId, quality.takeIf { explicitQuality }) }
        )
        if (!playback.canTryLegacy) return playback
        val room = playback.roomId
        return executeGet(
            url = "$host/room/v1/Room/playUrl?cid=$room&platform=web&quality=$quality",
            referer = "https://live.bilibili.com/$room",
            onHttpError = { LivePlayback(room, message = "获取直播地址失败（HTTP $it）", retryable = it == 408 || it >= 500) },
            onException = { LivePlayback(room, message = "直播连接失败，请检查网络", retryable = true) },
            onSuccess = { LivePlaybackParser.parseLegacy(it, room) }
        )
    }

    suspend fun fetchLiveHistoryDanmaku(roomId: Long): List<LiveHistoryDm> = executeGet(
        url = "https://api.live.bilibili.com/xlive/web-room/v1/dM/gethistory?roomid=$roomId",
        referer = "https://live.bilibili.com/$roomId",
        onHttpError = { emptyList() },
        onException = { emptyList() },
        onSuccess = { BiliExtParsers.parseLiveHistoryDanmakuResponse(it) }
    )

    suspend fun deleteHistory(kid: String): ApiOpResult {
        if (!kid.matches(Regex("(archive|live|pgc)_[1-9][0-9]*"))) {
            return ApiOpResult(false, "缺少有效的历史记录标识")
        }
        return postCsrfForm("https://api.bilibili.com/x/v2/history/delete", mapOf("kid" to kid))
    }

    suspend fun deleteFavorite(resourceId: Long, type: Int, folderId: Long): ApiOpResult {
        val fields = favoriteDeleteFields(resourceId, type, folderId)
            ?: return ApiOpResult(false, "缺少有效的收藏标识")
        return postCsrfForm("https://api.bilibili.com/x/v3/fav/resource/batch-del", fields)
    }

    companion object {
        internal fun favoriteDeleteFields(resourceId: Long, type: Int, folderId: Long): Map<String, String>? {
            if (resourceId <= 0 || type <= 0 || folderId <= 0) return null
            return mapOf("resources" to "$resourceId:$type", "media_id" to folderId.toString())
        }
    }

    internal data class Folder(val id: Long, val title: String, val selected: Boolean)

    internal suspend fun folders(mid: Long, aid: Long): List<Folder>? = executeGet(
        "https://api.bilibili.com/x/v3/fav/folder/created/list-all?up_mid=$mid&rid=$aid&type=2",
        onHttpError = { null }, onException = { null }
    ) { body ->
        val root = JsonParser.parseString(body).asJsonObject
        root.takeIf { it.optInt("code", -1) == 0 }?.optObj("data")?.optArr("list")?.mapNotNull {
            val f = it.asJsonObject
            val id = f.optLong("id").takeIf { n -> n > 0 } ?: return@mapNotNull null
            Folder(id, f.optStr("title"), f.optInt("fav_state") == 1)
        }
    }

    internal suspend fun createFolder(title: String) = postCsrfForm(
        "https://api.bilibili.com/x/v3/fav/folder/add", mapOf("title" to title, "privacy" to "1"))

    internal suspend fun setFolders(aid: Long, add: Set<Long>, remove: Set<Long>) = postCsrfForm(
        "https://api.bilibili.com/x/v3/fav/resource/deal", mapOf("rid" to aid.toString(), "type" to "2",
            "add_media_ids" to add.joinToString(","), "del_media_ids" to remove.joinToString(",")))

    internal suspend fun addLater(aid: Long) = postCsrfForm(
        "https://api.bilibili.com/x/v2/history/toview/add", mapOf("aid" to aid.toString()))

    internal suspend fun followSeries(id: Long, follow: Boolean) = postCsrfForm(
        "https://api.bilibili.com/pgc/web/follow/" + if (follow) "add" else "del", mapOf("season_id" to id.toString()))

    suspend fun deleteLaterWatch(aid: Long): ApiOpResult = postCsrfForm(
        "https://api.bilibili.com/x/v2/history/toview/del",
        mapOf("aid" to aid.toString())
    )

    suspend fun toggleCommentLike(
        oid: Long,
        rpid: Long,
        like: Boolean,
        replyType: Int = 1
    ): ApiOpResult = postCsrfForm(
        "https://api.bilibili.com/x/v2/reply/action",
        mapOf(
            "type" to replyType.toString(),
            "oid" to oid.toString(),
            "rpid" to rpid.toString(),
            "action" to if (like) "1" else "0"
        )
    )

    suspend fun toggleDynamicLike(
        dynamicId: String,
        uid: Long,
        like: Boolean
    ): ApiOpResult = postCsrfForm(
        "https://api.vc.bilibili.com/dynamic_like/v1/dynamic_like/thumb",
        mapOf(
            "dynamic_id" to dynamicId,
            "up" to if (like) "1" else "2",
            "uid" to uid.toString()
        )
    )

    suspend fun fetchComments(
        oid: Long,
        sort: Int,
        page: Int,
        replyType: Int = 1
    ): CommentPageResult = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/v2/reply?type=$replyType&oid=$oid&sort=$sort&pn=$page&ps=20")
                .build()
            client.newCall(req).execute().use { resp ->
                BiliExtParsers.parseCommentsResponse(resp.body?.string().orEmpty(), page)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CommentPageResult(ok = false, errorMessage = "评论加载失败: ${e.message}")
        }
    }

    suspend fun fetchCommentThread(
        oid: Long,
        rootComment: CommentEntry,
        page: Int,
        replyType: Int = 1
    ): CommentPageResult = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/v2/reply/reply?type=$replyType&oid=$oid&root=${rootComment.rpid}&pn=$page&ps=20")
                .build()
            client.newCall(req).execute().use { resp ->
                BiliExtParsers.parseCommentThreadResponse(resp.body?.string().orEmpty(), rootComment, page)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CommentPageResult(ok = false, errorMessage = "楼中楼加载失败: ${e.message}")
        }
    }

    data class SegDanmakuFetchResult(
        val ok: Boolean,
        val elems: List<DanmakuSegDecoder.SegDanmakuElem> = emptyList()
    )

    /**
     * Fetches a 6-minute segment of protobuf danmaku from `x/v2/dm/web/seg.so` (with WBI signing)
     * and decodes it with the zero-dependency [DanmakuSegDecoder].
     * Distinguishes a valid (possibly empty) response from HTTP/network errors so callers can retry.
     */
    suspend fun fetchSegDanmakuResult(
        cid: Long,
        aid: Long,
        segmentIndex: Int
    ): SegDanmakuFetchResult = withContext(Dispatchers.IO) {
        try {
            val params = LinkedHashMap<String, String>()
            params["type"] = "1"
            params["oid"] = cid.toString()
            if (aid > 0L) params["pid"] = aid.toString()
            params["segment_index"] = segmentIndex.toString()
            val req = Request.Builder().url(buildWbiUrl("https://api.bilibili.com/x/v2/dm/web/seg.so", params)).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext SegDanmakuFetchResult(ok = false)
                }
                val bytes = resp.body?.bytes() ?: return@withContext SegDanmakuFetchResult(ok = true)
                SegDanmakuFetchResult(ok = true, elems = DanmakuSegDecoder.decode(bytes))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            SegDanmakuFetchResult(ok = false)
        }
    }

    /**
     * Fetches Bilibili CC / AI subtitle cues for a video via `x/player/wbi/v2`.
     */
    internal suspend fun seekSheet(aid: Long, cid: Long): SeekSheet? = executeGet(
        "https://api.bilibili.com/x/player/videoshot?aid=$aid&cid=$cid&index=1",
        onHttpError = { null }, onException = { null }, onSuccess = SeekSheet::parse)

    internal suspend fun loadCues(track: SubtitleTrack): List<SubtitleCue> = executeGet(track.url,
        onHttpError = { emptyList() }, onException = { emptyList() }, onSuccess = BiliExtParsers::parseSubtitleCues)

    internal suspend fun fetchVideoSubtitles(
        aid: Long?,
        bvid: String?,
        cid: Long
    ): List<SubtitleTrack> = withContext(Dispatchers.IO) {
        if (cid <= 0L) return@withContext emptyList()
        try {
            val params = LinkedHashMap<String, String>()
            if (aid != null && aid > 0L) params["aid"] = aid.toString()
            if (!bvid.isNullOrEmpty()) params["bvid"] = bvid
            params["cid"] = cid.toString()
            val req = Request.Builder().url(buildWbiUrl("https://api.bilibili.com/x/player/wbi/v2", params)).build()
            client.newCall(req).execute().use { resp ->
                subtitleTracks(resp.body?.string().orEmpty())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Fetches a page of followers for [vmid] via `x/relation/followers`.
     */
    suspend fun fetchFollowers(
        vmid: Long,
        page: Int = 1,
        pageSize: Int = 20
    ): FollowersPageResult {
        if (vmid <= 0L) return FollowersPageResult(ok = false, errorMessage = "请先登录")
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 50)
        val url = "https://api.bilibili.com/x/relation/followers".toHttpUrl().newBuilder()
            .addQueryParameter("vmid", vmid.toString())
            .addQueryParameter("pn", safePage.toString())
            .addQueryParameter("ps", safeSize.toString())
            .addQueryParameter("order", "desc")
            .build()
            .toString()
        return executeGet(
            url = url,
            referer = "https://space.bilibili.com/$vmid/fans/fans",
            onHttpError = { FollowersPageResult(ok = false, errorMessage = "粉丝列表加载失败 (HTTP $it)") },
            onException = { FollowersPageResult(ok = false, errorMessage = "粉丝列表加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseFollowersResponse(it, safePage, safeSize) }
        )
    }

    /**
     * Fetches a page of followed UPs for [vmid] via `x/relation/followings`.
     */
    suspend fun fetchFollowings(
        vmid: Long,
        page: Int = 1,
        pageSize: Int = 50
    ): FollowersPageResult {
        if (vmid <= 0L) return FollowersPageResult(ok = false, errorMessage = "请先登录")
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 50)
        val url = "https://api.bilibili.com/x/relation/followings".toHttpUrl().newBuilder()
            .addQueryParameter("vmid", vmid.toString())
            .addQueryParameter("pn", safePage.toString())
            .addQueryParameter("ps", safeSize.toString())
            .addQueryParameter("order", "desc")
            .build()
            .toString()
        return executeGet(
            url = url,
            referer = "https://space.bilibili.com/$vmid/fans/follow",
            onHttpError = { FollowersPageResult(ok = false, errorMessage = "关注列表加载失败 (HTTP $it)") },
            onException = { FollowersPageResult(ok = false, errorMessage = "关注列表加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseFollowersResponse(it, safePage, safeSize) }
        )
    }

    /**
     * Fetches a page of chronological video dynamic uploads via
     * `x/polymer/web-dynamic/desktop/v1/feed/video` to determine each UP's latest upload time.
     */
    suspend fun fetchDynamicVideoFeedUps(
        page: Int = 1,
        offset: Long? = null
    ): DynamicVideoFeedUpsResult {
        val safePage = page.coerceAtLeast(1)
        val urlBuilder = "https://api.bilibili.com/x/polymer/web-dynamic/desktop/v1/feed/video".toHttpUrl().newBuilder()
            .addQueryParameter("page", safePage.toString())
        if (offset != null && offset > 0L) {
            urlBuilder.addQueryParameter("offset", offset.toString())
        }
        return executeGet(
            url = urlBuilder.build().toString(),
            referer = "https://t.bilibili.com/",
            onHttpError = { DynamicVideoFeedUpsResult(ok = false) },
            onException = { DynamicVideoFeedUpsResult(ok = false) },
            onSuccess = { BiliExtParsers.parseDynamicVideoFeedUpsResponse(it) }
        )
    }

    /**
     * Fetches a user's current Bilibili level (`0..6`) via `x/web-interface/card`.
     * Returns `-1` if unavailable.
     */
    suspend fun fetchUserLevel(mid: Long): Int = fetchUserCard(mid)?.level ?: -1

    /**
     * Fetches a user's profile card (name, face, level, vip, following/follower counts)
     * via `x/web-interface/card`.
     */
    suspend fun fetchUserCard(mid: Long): UserCardInfo? {
        if (mid <= 0L) return null
        val url = "https://api.bilibili.com/x/web-interface/card".toHttpUrl().newBuilder()
            .addQueryParameter("mid", mid.toString())
            .build()
            .toString()
        return executeGet(
            url = url,
            referer = "https://space.bilibili.com/$mid",
            onHttpError = { null },
            onException = { null },
            onSuccess = { BiliExtParsers.parseUserCard(it, mid) }
        )
    }

    /**
     * Fetches a user's full uploaded video list via WBI-signed `x/space/wbi/arc/search`,
     * supporting full historical pagination beyond `x/space/arc/list`'s recent cap.
     */
    suspend fun fetchUserVideos(
        mid: Long,
        page: Int = 1,
        pageSize: Int = 30
    ): UserVideosPageResult {
        if (mid <= 0L) return UserVideosPageResult(ok = false, errorMessage = "无效的用户 UID")
        ensureBuvidCookies()
        val safePage = page.coerceAtLeast(1)
        val safePs = pageSize.coerceIn(1, 50)
        val params = LinkedHashMap<String, String>().apply {
            put("mid", mid.toString())
            put("ps", safePs.toString())
            put("tid", "0")
            put("pn", safePage.toString())
            put("keyword", "")
            put("order", "pubdate")
            put("platform", "web")
            put("web_location", "1550101")
            put("order_avoided", "true")
        }
        val primary = executeGet(
            url = buildWbiUrl("https://api.bilibili.com/x/space/wbi/arc/search", params),
            referer = "https://space.bilibili.com/$mid/video",
            onHttpError = { UserVideosPageResult(ok = false, errorMessage = "投稿列表加载失败 (HTTP $it)") },
            onException = { UserVideosPageResult(ok = false, errorMessage = "投稿列表加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseUserVideosResponse(it, safePage, safePs) }
        )
        if (primary.ok) return primary

        val fallbackUrl = "https://api.bilibili.com/x/space/arc/list".toHttpUrl().newBuilder()
            .addQueryParameter("mid", mid.toString())
            .addQueryParameter("pn", safePage.toString())
            .addQueryParameter("ps", safePs.toString())
            .build()
            .toString()
        val fallback = executeGet(
            url = fallbackUrl,
            referer = "https://space.bilibili.com/$mid/video",
            onHttpError = { UserVideosPageResult(ok = false, errorMessage = primary.errorMessage.ifEmpty { "投稿列表加载失败 (HTTP $it)" }) },
            onException = { UserVideosPageResult(ok = false, errorMessage = primary.errorMessage.ifEmpty { "投稿列表加载失败: ${it.message ?: "网络异常"}" }) },
            onSuccess = { BiliExtParsers.parseUserVideosLegacyResponse(it, safePage, safePs) }
        )
        return if (fallback.ok) fallback else primary
    }

    /**
     * Fetches a user's space dynamics via `x/polymer/web-dynamic/v1/feed/space`.
     */
    suspend fun fetchUserSpaceDynamics(
        mid: Long,
        offset: String = ""
    ): SpaceDynamicPageResult {
        if (mid <= 0L) return SpaceDynamicPageResult(ok = false, errorMessage = "无效的用户 UID")
        val params = LinkedHashMap<String, String>().apply {
            put("host_mid", mid.toString())
            if (offset.isNotEmpty()) put("offset", offset)
            put("timezone_offset", "-480")
            put("features", "itemOpusStyle")
        }
        return executeGet(
            url = buildWbiUrl("https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/space", params),
            referer = "https://space.bilibili.com/$mid/dynamic",
            onHttpError = { SpaceDynamicPageResult(ok = false, errorMessage = "动态加载失败 (HTTP $it)") },
            onException = { SpaceDynamicPageResult(ok = false, errorMessage = "动态加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseSpaceDynamicsResponse(it) }
        )
    }

    /**
     * Fetches a user's UGC collections (合集) and series (系列) via
     * `x/polymer/web-space/seasons_series_list`.
     */
    suspend fun fetchUserSeasonsAndSeries(
        mid: Long,
        page: Int = 1,
        pageSize: Int = 20
    ): CollectionsPageResult {
        if (mid <= 0L) return CollectionsPageResult(ok = false, errorMessage = "无效的用户 UID")
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 20)
        val url = "https://api.bilibili.com/x/polymer/web-space/seasons_series_list".toHttpUrl().newBuilder()
            .addQueryParameter("mid", mid.toString())
            .addQueryParameter("page_num", safePage.toString())
            .addQueryParameter("page_size", safeSize.toString())
            .build()
            .toString()
        return executeGet(
            url = url,
            referer = "https://space.bilibili.com/$mid/channel/collectiondetail",
            onHttpError = { CollectionsPageResult(ok = false, errorMessage = "合集与系列加载失败 (HTTP $it)") },
            onException = { CollectionsPageResult(ok = false, errorMessage = "合集与系列加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseSeasonsSeriesResponse(it, safePage, safeSize) }
        )
    }

    /**
     * Fetches videos inside a specific UGC collection (合集) or series (系列).
     */
    suspend fun fetchCollectionVideos(
        mid: Long,
        collectionId: Long,
        isSeason: Boolean,
        page: Int = 1,
        pageSize: Int = 20
    ): CollectionVideosPageResult {
        if (mid <= 0L || collectionId <= 0L) {
            return CollectionVideosPageResult(ok = false, errorMessage = "无效的合集参数")
        }
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 30)
        val url = if (isSeason) {
            "https://api.bilibili.com/x/polymer/web-space/seasons_archives_list".toHttpUrl().newBuilder()
                .addQueryParameter("mid", mid.toString())
                .addQueryParameter("season_id", collectionId.toString())
                .addQueryParameter("sort_reverse", "false")
                .addQueryParameter("page_num", safePage.toString())
                .addQueryParameter("page_size", safeSize.toString())
                .build()
        } else {
            "https://api.bilibili.com/x/series/archives".toHttpUrl().newBuilder()
                .addQueryParameter("mid", mid.toString())
                .addQueryParameter("series_id", collectionId.toString())
                .addQueryParameter("only_normal", "true")
                .addQueryParameter("sort", "desc")
                .addQueryParameter("pn", safePage.toString())
                .addQueryParameter("ps", safeSize.toString())
                .build()
        }.toString()
        return executeGet(
            url = url,
            referer = "https://space.bilibili.com/$mid",
            onHttpError = { CollectionVideosPageResult(ok = false, errorMessage = "合集视频加载失败 (HTTP $it)") },
            onException = { CollectionVideosPageResult(ok = false, errorMessage = "合集视频加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseCollectionVideosResponse(it, safePage, safeSize) }
        )
    }

    private suspend fun postCsrfForm(url: String, fields: Map<String, String>): ApiOpResult {
        // Keep the caller's session even if the IO dispatcher is busy during an account switch.
        val sessionClient = client
        return withContext(Dispatchers.IO) {
            val csrf = networkManager.getCsrfToken()
            if (client !== sessionClient) {
                return@withContext ApiOpResult(false, "账号已切换，请重试")
            }
            if (csrf.isEmpty()) {
                return@withContext ApiOpResult(false, "请先登录")
            }
            try {
                val formBuilder = FormBody.Builder()
                fields.forEach { (k, v) -> formBuilder.add(k, v) }
                formBuilder.add("csrf", csrf)
                val req = Request.Builder()
                    .url(url)
                    .post(formBuilder.build())
                    .build()
                sessionClient.newCall(req).execute().use { resp ->
                    BiliExtParsers.parseCsrfOpResponse(resp.body?.string().orEmpty())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ApiOpResult(false, "操作失败: ${e.message ?: "网络异常"}")
            }
        }
    }
}
