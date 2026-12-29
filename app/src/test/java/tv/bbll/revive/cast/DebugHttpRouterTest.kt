package tv.bbll.revive.cast

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.util.AppLog

class DebugHttpRouterTest {

    @Test
    fun parseQueryParams_decodesKeysAndValues() {
        val params = DebugHttpRouter.parseQueryParams("level=W&q=%E6%B5%8B%E8%AF%95%20tag&empty=&flag")
        assertEquals("W", params["level"])
        assertEquals("测试 tag", params["q"])
        assertEquals("", params["empty"])
        assertEquals("", params["flag"])
    }

    @Test
    fun routesDebugAndLogEndpointsWithGsonPayloads() {
        AppLog.applyConfig("D", 500, false)
        AppLog.clear()
        AppLog.i("TestTag", "hello router")
        AppLog.e("TestTag", "boom error")

        val router = DebugHttpRouter { "<html>ok</html>" }

        val html = router.route("/debug", emptyMap())
        assertNotNull(html)
        assertEquals("<html>ok</html>", html!!.body)
        assertTrue(html.contentType.startsWith("text/html"))

        val logsJson = router.route("/logs.json", mapOf("level" to "E", "q" to "boom"))
        assertNotNull(logsJson)
        val parsed = JsonParser.parseString(logsJson!!.body).asJsonObject
        assertEquals(1, parsed.get("count").asInt)
        assertEquals(1, parsed.getAsJsonArray("logs").size())

        val logsTxt = router.route("/logs.txt", mapOf("level" to "E"))
        assertNotNull(logsTxt)
        assertTrue(logsTxt!!.body.contains("boom error"))

        val clearReply = router.route("/logs/clear", emptyMap())
        assertEquals("""{"ok":true}""", clearReply?.body)
        assertEquals(0, AppLog.count())

        assertNull(router.route("/description.xml", emptyMap()))
    }
}
