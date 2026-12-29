package tv.bbll.revive.data.account

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import tv.bbll.revive.network.GsonExt.optInt
import tv.bbll.revive.network.GsonExt.optLong
import tv.bbll.revive.network.GsonExt.optObj
import tv.bbll.revive.network.GsonExt.optStr

/**
 * Multi-account store backed by SharedPreferences ("BBLL_ACCOUNTS").
 * Each account keeps its profile metadata alongside a snapshot of its
 * CookiePersistence entries so switching accounts is instantaneous and
 * never invalidates other accounts' server-side sessions.
 */
class AccountManager(context: Context) {

    data class SavedAccount(
        val mid: Long,
        val nickname: String,
        val avatar: String,
        val level: Int,
        val vipLabel: String,
        val cookies: Map<String, String>
    )

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun listAccounts(): List<SavedAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS, null).orEmpty()
        return parseAccountsJson(raw)
    }

    fun saveAccount(account: SavedAccount) {
        if (account.mid <= 0L || account.cookies.isEmpty()) return
        val current = listAccounts().toMutableList()
        val idx = current.indexOfFirst { it.mid == account.mid }
        if (idx >= 0) {
            current[idx] = account
        } else {
            current.add(account)
        }
        persist(current)
    }

    fun removeAccount(mid: Long) {
        if (mid <= 0L) return
        val filtered = listAccounts().filterNot { it.mid == mid }
        persist(filtered)
    }

    private fun persist(accounts: List<SavedAccount>) {
        prefs.edit().putString(KEY_ACCOUNTS, serializeAccountsJson(accounts)).apply()
    }

    companion object {
        const val PREFS_NAME = "BBLL_ACCOUNTS"
        const val KEY_ACCOUNTS = "saved_accounts_v1"

        fun parseAccountsJson(raw: String): List<SavedAccount> {
            if (raw.isEmpty()) return emptyList()
            return runCatching {
                val root = JsonParser.parseString(raw)
                if (!root.isJsonArray) return@runCatching emptyList()
                val arr = root.asJsonArray
                val result = mutableListOf<SavedAccount>()
                for (elem in arr) {
                    if (!elem.isJsonObject) continue
                    val obj = elem.asJsonObject
                    val mid = obj.optLong("mid", 0L)
                    if (mid <= 0L) continue
                    val cookieMap = LinkedHashMap<String, String>()
                    val cookiesObj = obj.optObj("cookies")
                    if (cookiesObj != null) {
                        for ((k, v) in cookiesObj.entrySet()) {
                            cookieMap[k] = if (v.isJsonNull) "" else v.asString
                        }
                    }
                    result.add(
                        SavedAccount(
                            mid = mid,
                            nickname = obj.optStr("nickname"),
                            avatar = obj.optStr("avatar"),
                            level = obj.optInt("level", 0),
                            vipLabel = obj.optStr("vipLabel"),
                            cookies = cookieMap
                        )
                    )
                }
                result
            }.getOrDefault(emptyList())
        }

        fun serializeAccountsJson(accounts: List<SavedAccount>): String {
            val arr = JsonArray()
            accounts.forEach { acc ->
                val obj = JsonObject().apply {
                    addProperty("mid", acc.mid)
                    addProperty("nickname", acc.nickname)
                    addProperty("avatar", acc.avatar)
                    addProperty("level", acc.level)
                    addProperty("vipLabel", acc.vipLabel)
                    val cObj = JsonObject()
                    acc.cookies.forEach { (k, v) -> cObj.addProperty(k, v) }
                    add("cookies", cObj)
                }
                arr.add(obj)
            }
            return arr.toString()
        }
    }
}
