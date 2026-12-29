package tv.bbll.revive.network

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit
import tv.bbll.revive.model.user.SignInResultModel
import tv.bbll.revive.network.response.BaseResponse

class SessionCookiesTest {
    private val passport = "https://passport.bilibili.com/".toHttpUrl()
    private val api = "https://api.bilibili.com/".toHttpUrl()
    private val owner = OkHttpClient()
    // These tests exercise the exact boundary after the response headers arrive. No requests are sent.
    private val service = Retrofit.Builder().baseUrl(api).build().create(ApiService::class.java)

    private fun cookie(name: String, value: String) =
        Cookie.Builder().name(name).value(value).domain("bilibili.com").path("/").build()

    private fun response(status: Int = 0) = BaseResponse<SignInResultModel>().apply {
        code = 0
        data = SignInResultModel().apply { code = status }
    }

    @Test fun lateSuccessfulPollCannotReplaceRestoredAccount() {
        val first = cookie("SESSDATA", "first")
        val restored = TemporaryCookieJar(listOf(first))
        val attempt = TemporaryCookieJar.forLogin(restored.loadForRequest(passport))
        val login = QrLoginSession(owner, attempt, service)
        val next = owner.newBuilder().cookieJar(SessionCookieJar(restored)).build()
        attempt.saveFromResponse(passport, listOf(cookie("SESSDATA", "next")))
        assertNull(login.confirmedCookies(next, response()))
        assertEquals(listOf(first), next.cookieJar.loadForRequest(api))
    }

    @Test fun loginRequiresCurrentSuccessfulResponseAndFreshCookies() {
        val device = cookie("buvid3", "device")
        val attempt = TemporaryCookieJar.forLogin(listOf(device, cookie("SESSDATA", "first"), cookie("bili_jct", "old")))
        val login = QrLoginSession(owner, attempt, service)
        assertEquals(listOf(device), attempt.loadForRequest(passport))
        assertNull(login.confirmedCookies(owner, response()))
        val passportOnly = Cookie.Builder().name("passport").value("token").hostOnlyDomain(passport.host).build()
        val second = cookie("SESSDATA", "second")
        val csrf = cookie("bili_jct", "new")
        attempt.saveFromResponse(passport, listOf(second, csrf, passportOnly))
        assertNull(login.confirmedCookies(owner, response(86090)))
        assertNull(login.confirmedCookies(owner, response().apply { code = -101 }))
        assertEquals(setOf(device, second, csrf, passportOnly), login.confirmedCookies(owner, response())?.toSet())
    }

    @Test fun detachedLogoutAndInFlightRequestsCannotWriteToNewSession() {
        val first = cookie("SESSDATA", "first")
        val second = cookie("SESSDATA", "second")
        val store = TemporaryCookieJar(listOf(first))
        val previous = SessionCookieJar(store)
        val logout = TemporaryCookieJar(previous.loadForRequest(passport))
        previous.revoke()
        val current = SessionCookieJar(store)
        current.saveFromResponse(passport, listOf(second))
        assertTrue(previous.loadForRequest(api).isEmpty())
        assertEquals(listOf(first), logout.loadForRequest(passport))
        logout.saveFromResponse(passport, listOf(cookie("SESSDATA", "removed")))
        previous.saveFromResponse(passport, listOf(first))
        assertEquals(listOf(second), current.loadForRequest(api))
    }
}
