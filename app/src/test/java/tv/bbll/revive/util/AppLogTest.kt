package tv.bbll.revive.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLogTest {

    @Test
    fun sanitizeUrl_redactsSensitiveQueryParameters() {
        val raw = "https://api.bilibili.com/x/web-interface/view?bvid=BV1xx&csrf=secret123&SESSDATA=abc&pn=1"
        val safe = AppLog.sanitizeUrl(raw)
        assertTrue(safe.contains("bvid=BV1xx"))
        assertTrue(safe.contains("pn=1"))
        assertTrue(safe.contains("csrf=***"))
        assertTrue(safe.contains("SESSDATA=***"))
        assertFalse(safe.contains("secret123"))
        assertFalse(safe.contains("abc"))
    }

    @Test
    fun appendAndSnapshot_filtersByLevelAndKeywordAndSkipsMediaAssets() {
        AppLog.applyConfig("D", 2000, true)
        AppLog.clear()
        AppLog.d("TestTag", "debug hello")
        AppLog.i("TestTag", "info target")
        AppLog.w("OtherTag", "warn target")
        AppLog.e("OtherTag", "error crash")

        // Successful image/video CDN requests should be skipped
        AppLog.logHttp("GET", "https://i0.hdslb.com/bfs/archive/abc.jpg", 200, 12, null)
        // Failed CDN requests and API calls should be logged
        AppLog.logHttp("GET", "https://api.bilibili.com/x/space/wbi/arc/search?mid=123", 200, 45, null)
        AppLog.logHttp("GET", "https://i0.hdslb.com/bfs/archive/bad.jpg", 404, 15, null)

        val all = AppLog.snapshot()
        assertEquals(6, all.size)
        assertEquals(2, AppLog.snapshot(minLevel = AppLog.Level.W, query = "OtherTag").size)
        assertEquals(2, AppLog.snapshot(query = "target").size)
        assertTrue(all.any { it.tag == "HTTP" && it.message.contains("arc/search") })
        assertTrue(all.any { it.tag == "HTTP" && it.message.contains("404") })
        assertFalse(all.any { it.message.contains("abc.jpg") })
    }

    @Test
    fun isEnabled_reflectsConfiguredMinLevel() {
        AppLog.applyConfig("E", 500, false)
        assertFalse(AppLog.isEnabled(AppLog.Level.D))
        assertFalse(AppLog.isEnabled(AppLog.Level.I))
        assertFalse(AppLog.isEnabled(AppLog.Level.W))
        assertTrue(AppLog.isEnabled(AppLog.Level.E))

        AppLog.applyConfig("I", 500, false)
        assertFalse(AppLog.isEnabled(AppLog.Level.D))
        assertTrue(AppLog.isEnabled(AppLog.Level.I))
        assertTrue(AppLog.isEnabled(AppLog.Level.W))

        AppLog.applyConfig("D", 500, false)
        assertTrue(AppLog.isEnabled(AppLog.Level.D))
    }

    @Test
    fun uiDebugTracer_allowsNavKeysAndIgnoresTextKeys() {
        assertTrue(UiDebugTracer.isNavigationOrControlKey(android.view.KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(UiDebugTracer.isNavigationOrControlKey(android.view.KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(UiDebugTracer.isNavigationOrControlKey(android.view.KeyEvent.KEYCODE_BACK))
        assertFalse(UiDebugTracer.isNavigationOrControlKey(android.view.KeyEvent.KEYCODE_A))
        assertFalse(UiDebugTracer.isNavigationOrControlKey(android.view.KeyEvent.KEYCODE_0))
    }
}
