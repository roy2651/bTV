package tv.bbll.revive.data.prefs

import com.google.gson.JsonArray
import com.google.gson.JsonParser

/**
 * Pure-JVM, R8-safe Gson serializer/mutator for search history stored in [AppPreferences.searchHistoryJson].
 */
object SearchHistoryStore {

    const val MAX_HISTORY_SIZE = 20

    fun parse(rawJson: String): MutableList<String> {
        if (rawJson.isBlank()) return mutableListOf()
        return runCatching {
            val root = JsonParser.parseString(rawJson)
            if (!root.isJsonArray) return@runCatching mutableListOf()
            val out = mutableListOf<String>()
            for (el in root.asJsonArray) {
                if (el.isJsonPrimitive) {
                    val s = el.asString.trim()
                    if (s.isNotEmpty()) out.add(s)
                }
            }
            out
        }.getOrDefault(mutableListOf())
    }

    fun serialize(items: List<String>, maxItems: Int = MAX_HISTORY_SIZE): String {
        val arr = JsonArray()
        items.take(maxItems).forEach { arr.add(it) }
        return arr.toString()
    }

    fun record(history: MutableList<String>, keyword: String, maxItems: Int = MAX_HISTORY_SIZE): Boolean {
        val kw = keyword.trim()
        if (kw.isEmpty()) return false
        history.remove(kw)
        history.add(0, kw)
        if (history.size > maxItems) {
            history.subList(maxItems, history.size).clear()
        }
        return true
    }
}
