package tv.bbll.revive.network

import com.franmontiel.persistentcookiejar.cache.SetCookieCache
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import retrofit2.awaitResponse
import tv.bbll.revive.model.user.ScanQrModel
import tv.bbll.revive.model.user.SignInResultModel
import tv.bbll.revive.network.response.BaseResponse

/** Each OkHttp client keeps this handle for its lifetime, including queued calls and redirects. */
internal class SessionCookieJar(private val store: CookieJar) : CookieJar {
    private var active = true

    @Synchronized
    fun revoke() {
        active = false
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        if (active) store.loadForRequest(url) else emptyList()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (active) store.saveFromResponse(url, cookies)
    }
}

/** The passport endpoints can set cookies before Retrofit delivers a response to the UI. */
internal class TemporaryCookieJar(seed: List<Cookie>) : CookieJar {
    private val cache = SetCookieCache().apply { addAll(seed) }

    @Synchronized
    fun snapshot(): List<Cookie> {
        val now = System.currentTimeMillis()
        return cache.filter { it.expiresAt > now }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = snapshot().filter { it.matches(url) }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cache.addAll(cookies)
    }

    companion object {
        // A new QR attempt can reuse device identifiers but never an existing account.
        private val deviceCookies = setOf("buvid3", "buvid4", "b_nut", "bili_ticket", "bili_ticket_expires")

        @JvmStatic
        fun forLogin(seed: List<Cookie>) = TemporaryCookieJar(seed.filter { it.name in deviceCookies })
    }
}

internal class QrLoginSession(
    private val owner: OkHttpClient,
    private val cookies: TemporaryCookieJar,
    private val service: ApiService
) {
    suspend fun generate(): ScanQrModel? =
        service.getSignInQrCode("https://passport.bilibili.com/x/passport-login/web/qrcode/generate")
            .awaitResponse().body()?.takeIf { it.code == 0 }?.data

    suspend fun poll(key: String): BaseResponse<SignInResultModel>? =
        service.checkSignInResult("https://passport.bilibili.com/x/passport-login/web/qrcode/poll", key)
            .awaitResponse().body()

    fun confirmedCookies(
        current: OkHttpClient,
        result: BaseResponse<SignInResultModel>
    ): List<Cookie>? {
        if (current !== owner || result.code != 0 || result.data?.code != 0) return null
        val api = "https://api.bilibili.com/".toHttpUrl()
        // Keep passport-specific cookies for logout too, but only accept an API-usable session.
        val all = cookies.snapshot()
        return all.takeIf { list -> list.any { it.name == "SESSDATA" && it.value.isNotBlank() && it.matches(api) } }
    }
}
