package tv.bbll.revive.data

import android.content.Context
import com.google.gson.Gson
import tv.bbll.revive.AppState
import tv.bbll.revive.model.WatchEntry
import tv.bbll.revive.model.mergedProgress
import tv.bbll.revive.model.video.HistoryVideoModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.HistoryListResponse
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaKind

/** Access on the UI thread. In-flight requests are bound to their original account. */
internal class WatchLibrary(context: Context, private val state: AppState) {
    private val storage = context.getSharedPreferences("watch_library", Context.MODE_PRIVATE)
    private val gson = Gson()
    val owner get() = state.userMid.coerceAtLeast(0)
    private var loaded = -1L
    private var entries = emptyList<WatchEntry>()
    val changes = androidx.lifecycle.MutableLiveData<Unit>()
    private var revision = 0L
    private fun read(key: String): List<WatchEntry> = runCatching {
        gson.fromJson(storage.getString("$owner:$key", "[]"), Array<WatchEntry>::class.java).filterNotNull()
    }.getOrDefault(emptyList())

    fun invalidateSession() {
        revision++
        loaded = -1L
        entries = emptyList()
        changes.postValue(Unit)
        liveChanges.postValue(Unit)
    }

    fun history(): List<WatchEntry> {
        if (loaded != owner) {
            loaded = owner
            entries = read("history")
        }
        return entries
    }

    fun find(aid: Long, bv: String, ep: Long = 0, season: Long = 0, cid: Long = 0) =
        history().firstOrNull { it.matches(aid, bv, ep, season, cid) }

    fun save(data: List<WatchEntry>) {
        loaded = owner
        entries = data
        changes.postValue(Unit)
        storage.edit().putString("$owner:history", gson.toJson(data)).apply()
    }

    fun record(item: WatchEntry) {
        save(mergedProgress(history(), listOf(item), localWrite = true))
    }

    fun forget(card: MediaCardItem) {
        revision++
        save(history().filterNot {
            if (card.seasonId > 0) it.season == card.seasonId || (card.epId > 0 && it.ep == card.epId)
            else it.matches(card.aid, card.bvid, card.epId)
        })
    }

    fun sync(network: NetworkManager, done: () -> Unit) {
        val user = owner
        if (user <= 0) return
        val client = network.httpClient
        val token = ++revision
        network.getHistory(0, 30, object : NetResultCallback<BaseResponse<HistoryListResponse>> {
            override fun onResponse(response: BaseResponse<HistoryListResponse>?) {
                if (owner != user || client !== network.httpClient || token != revision || response?.code != 0) return
                val rows = response.data?.list.orEmpty().mapNotNull(::fromHistory)
                if (rows.isNotEmpty()) save(mergedProgress(history(), rows))
                done()
            }
            override fun onFailure(th: Throwable?) = Unit
        })
    }

    private fun fromHistory(h: HistoryVideoModel): WatchEntry? {
        val info = h.history ?: return null
        if (info.business !in listOf("archive", "pgc") || h.progress == 0L) return null
        val pgc = info.business == "pgc"
        if (pgc && info.epid <= 0) return null
        return WatchEntry(if (pgc) 0 else info.oid, if (pgc) "" else info.bvid.orEmpty(), info.cid,
            if (pgc) info.epid else 0, if (pgc) info.seasonId.takeIf { it > 0 } ?: info.oid else 0, h.title.orEmpty(),
            h.cover.orEmpty(), h.author_name.orEmpty(), h.progress, h.duration, h.view_at, mid = h.author_mid.orEmpty())
    }

    val liveChanges = androidx.lifecycle.MutableLiveData<Unit>()
    fun list(key: String) = read(key)
    fun remember(key: String, entry: WatchEntry, max: Int = 40) {
        val items = listOf(entry) + read(key).filterNot { it.samePart(entry) }
        storage.edit().putString("$owner:$key", gson.toJson(items.take(max))).apply()
        if (key == "pinned") liveChanges.postValue(Unit)
    }
    fun remove(key: String, id: Long) {
        storage.edit().putString("$owner:$key", gson.toJson(read(key).filterNot {
            if (it.room > 0) it.room == id else it.season == id
        })).apply()
        if (key == "pinned") liveChanges.postValue(Unit)
    }

    var homeZones: String?
        get() = storage.getString("$owner:homeZones", null)
        set(value) { storage.edit().putString("$owner:homeZones", value).apply() }

    var reminders: Boolean
        get() = owner > 0 && storage.getBoolean("$owner:reminders", false)
        set(value) { storage.edit().putBoolean("$owner:reminders", value).apply() }

    fun rules() = storage.getStringSet("$owner:rules", emptySet()).orEmpty().toSet()
    fun rule(value: String, add: Boolean) {
        val next = if (add) rules() + value else rules() - value
        storage.edit().putStringSet("$owner:rules", next.toList().takeLast(500).toSet()).apply()
    }
}

internal fun WatchEntry.card() = MediaCardItem(title, cover, owner, aid = aid, bvid = bvid,
    cid = cid, seasonId = season, epId = ep, resumeSec = resume, roomId = room, upMid = mid,
    kind = when { room > 0 -> MediaKind.LIVE; ep > 0 || season > 0 -> MediaKind.PGC; else -> MediaKind.VIDEO })

internal fun MediaCardItem.entry() = WatchEntry(aid, bvid, cid, epId, seasonId, title,
    coverUrl, upName, resumeSec, room = roomId, mid = upMid)
