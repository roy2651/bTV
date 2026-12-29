package tv.bbll.revive.util

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import tv.bbll.revive.network.GsonExt.optLong
import tv.bbll.revive.network.GsonExt.optObj
import java.io.File

/**
 * Lightweight, reflection-free, disk-backed cache mapping UP主 UID -> latest video upload timestamp
 * (in Unix seconds) plus cache fetch timestamp (in epoch millis).
 *
 * Used by "按更新时间" sorting so inactive UPs outside the recent dynamic video feed still sort
 * accurately without re-querying `arc/search` on every visit.
 */
class UpLatestPubCache(
    private val cacheFile: File,
    private val ttlMs: Long = DEFAULT_TTL_MS
) {
    data class Entry(
        val latestUpdateSec: Long,
        val fetchedAtMs: Long
    )

    private val entries = LinkedHashMap<String, Entry>()
    private var loaded = false
    private var dirty = false

    @Synchronized
    fun loadIfNeeded() {
        if (loaded) return
        loaded = true
        if (!cacheFile.exists()) return
        runCatching {
            val root = JsonParser.parseString(cacheFile.readText(Charsets.UTF_8)).asJsonObject
            for ((uid, el) in root.entrySet()) {
                val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val pub = obj.optLong("pub", -1L)
                val ts = obj.optLong("ts", 0L)
                if (uid.isNotEmpty() && pub >= 0L && ts > 0L) {
                    entries[uid] = Entry(pub, ts)
                }
            }
        }
    }

    @Synchronized
    fun getTimestamp(uid: String): Long? {
        loadIfNeeded()
        return entries[uid]?.latestUpdateSec
    }

    @Synchronized
    fun isFresh(uid: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        loadIfNeeded()
        val e = entries[uid] ?: return false
        return nowMs - e.fetchedAtMs in 0L..ttlMs
    }

    @Synchronized
    fun put(uid: String, latestUpdateSec: Long, nowMs: Long = System.currentTimeMillis()) {
        loadIfNeeded()
        if (uid.isEmpty()) return
        val safePub = latestUpdateSec.coerceAtLeast(0L)
        val prev = entries[uid]
        if (prev == null || prev.latestUpdateSec != safePub || nowMs - prev.fetchedAtMs > 60_000L) {
            entries[uid] = Entry(safePub, nowMs)
            dirty = true
        }
    }

    /**
     * Updates an entry only if [latestUpdateSec] is newer than what is already cached
     * (or if the entry did not exist yet). Useful when ingesting items from the recent dynamic feed.
     */
    @Synchronized
    fun putIfNewer(uid: String, latestUpdateSec: Long, nowMs: Long = System.currentTimeMillis()) {
        loadIfNeeded()
        if (uid.isEmpty() || latestUpdateSec <= 0L) return
        val prev = entries[uid]
        if (prev == null || latestUpdateSec >= prev.latestUpdateSec) {
            entries[uid] = Entry(latestUpdateSec, nowMs)
            dirty = true
        }
    }

    @Synchronized
    fun snapshotTimestamps(): Map<String, Long> {
        loadIfNeeded()
        val out = HashMap<String, Long>(entries.size)
        for ((uid, entry) in entries) {
            out[uid] = entry.latestUpdateSec
        }
        return out
    }

    @Synchronized
    fun flush() {
        if (!dirty) return
        dirty = false
        runCatching {
            cacheFile.parentFile?.mkdirs()
            val root = JsonObject()
            for ((uid, entry) in entries) {
                val obj = JsonObject()
                obj.addProperty("pub", entry.latestUpdateSec)
                obj.addProperty("ts", entry.fetchedAtMs)
                root.add(uid, obj)
            }
            val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(cacheFile)) {
                cacheFile.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    companion object {
        const val DEFAULT_TTL_MS = 24L * 60L * 60L * 1000L // 24 hours
        const val CACHE_FILE_NAME = "up_latest_pub_cache_v1.json"
    }
}
