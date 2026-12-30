package tv.bbll.revive.network

import org.junit.Assert.*
import org.junit.Test

class LivePlaybackParserTest {
    private fun parse(data: String) =
        LivePlaybackParser.parse("""{"code":0,"data":{"room_id":87654321,$data}}""", 8)

    private fun format(name: String, codec: String) = """
        {"format_name":"$name","codec":[{"codec_name":"$codec","current_qn":250,
          "base_url":"/$codec/$name?","url_info":[
          {"host":"https://a.example.com","extra":"v=1&test=%2B"},
          {"host":"https://b.example.com","extra":"v=2"},
          {"host":"http://legacy.example.com","extra":"v=3"}]}]}
    """

    @Test fun resolvesShortIdsAndKeepsExactCdnParameters() {
        val result = parse("""
          "live_status":1,"playurl_info":{"playurl":{"stream":[
          {"format":[${format("flv","avc")}]},
          {"format":[${format("fmp4","hevc")},${format("ts","avc")},${format("ts","avc")}]}]}}
        """)
        assertEquals(87654321L, result.roomId)
        assertEquals(6, result.sources.size)
        assertEquals("https://a.example.com/avc/ts?v=1&test=%2B", result.sources[0].url)
        assertTrue(result.sources[0].hls)
        assertEquals(250, result.sources[0].quality)
        assertFalse(result.sources[1].hls)
        assertTrue(result.sources[2].url.startsWith("https://b."))
        assertTrue(result.sources.last().url.contains("hevc"))
    }

    @Test fun explicitQualityCanPreferHevcWhileKeepingAvcFallback() {
        fun stream(codec: String, qn: Int) = format("ts", codec).replace(
            """"current_qn":250""", """"current_qn":$qn,"accept_qn":[10000,$qn,null,"bad"]"""
        )
        val body = """{"code":0,"data":{"playurl_info":{"playurl":{
          "g_qn_desc":[{"qn":150,"desc":"高清"}],
          "stream":[{"format":[${stream("avc",250)},${stream("hevc",400)}]}]}}}}"""
        val auto = LivePlaybackParser.parse(body, 8)
        assertEquals(setOf(10000, 400, 250), auto.availableQualities)
        assertEquals(250, auto.sources.first().quality)
        val manual = LivePlaybackParser.parse(body, 8, preferredQuality = 400)
        assertEquals(listOf(400, 400, 250, 250), manual.sources.map { it.quality })
        assertEquals(250, LivePlaybackParser.parse(body, 8, preferredQuality = 150).sources.first().quality)
    }

    @Test fun unsupportedOrInsecureStreamsDoNotAdvertiseTiers() {
        val invalid = format("flv", "hevc").replace("250,", "400, \"accept_qn\":[400],")
        val insecure = format("ts", "avc").replace("https:", "http:").replace("250,", "150, \"accept_qn\":[150],")
        val valid = format("ts", "avc").replace("250,", "250, \"accept_qn\":[250,80],")
        val result = parse(""""playurl_info":{"playurl":{"stream":[{"format":[$invalid,$insecure,$valid]}]}}""")
        assertEquals(setOf(250, 80), result.availableQualities)
    }

    @Test fun offlineRestrictedAndReplayRoomsAreTerminal() {
        for (fields in listOf("\"live_status\":0", "\"live_status\":2", "\"encrypted\":true",
                "\"is_hidden\":true", "\"is_locked\":true")) {
            val playback = parse(fields)
            assertTrue(playback.sources.isEmpty())
            assertTrue(playback.message.isNotBlank())
            assertFalse(playback.canTryLegacy)
        }
    }

    @Test fun platformDenialsDoNotFallBack() {
        for (code in listOf(-101, -352, -412, 60004)) {
            val result = LivePlaybackParser.parse("""{"code":$code,"data":null}""", 10)
            assertFalse(result.canTryLegacy)
            assertTrue(result.sources.isEmpty())
            assertTrue(result.message.isNotBlank())
        }
    }

    @Test fun missingFormatsAllowCompatibilityApi() {
        assertTrue(parse(""" "live_status":1,"playurl_info":null """).canTryLegacy)
    }

    @Test fun legacyUrlValidationAndContainerDetection() {
        val result = LivePlaybackParser.parseLegacy("""
            {"code":0,"data":{"durl":[{"url":"file:///bad"},null,
            {"url":"https://a.example.com/live.m3u8?t=1"},
            {"url":"https://a.example.com/live.flv?t=1"}]}}
        """, 42)
        assertEquals(listOf(true, false), result.sources.map { it.hls })
        assertEquals(42L, result.roomId)
    }
}
