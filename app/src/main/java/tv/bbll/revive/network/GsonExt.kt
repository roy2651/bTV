package tv.bbll.revive.network

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/**
 * Reflection-free, R8-safe, pure-JVM helpers for traversing Gson [JsonObject] trees.
 */
internal object GsonExt {

    fun JsonObject.optStr(key: String, default: String = ""): String =
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: default

    fun JsonObject.optInt(key: String, default: Int = 0): Int =
        runCatching { get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt }.getOrNull() ?: default

    fun JsonObject.optLong(key: String, default: Long = 0L): Long =
        runCatching { get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asLong }.getOrNull() ?: default

    fun JsonObject.optDouble(key: String, default: Double = 0.0): Double =
        runCatching { get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble }.getOrNull() ?: default

    fun JsonObject.optBool(key: String, default: Boolean = false): Boolean =
        runCatching { get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asBoolean }.getOrNull() ?: default

    fun JsonObject.optObj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    fun JsonObject.optArr(key: String): JsonArray? =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray
}
