package tv.bbll.revive.cast

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastCommandDispatcherTest {

    private class FakeBridge : CastPlayerBridge {
        var lastPlay: CastPlayRequest? = null
        var paused = 0
        var resumed = 0
        var stopped = 0
        var lastSeekMs: Long = -1L
        var lastSpeed: Float = -1f
        var lastDanmaku: Boolean? = null
        var lastQuality: Int = -1
        var playbackState = CastPlaybackState(
            status = CastPlaybackState.STATUS_PLAYING,
            positionMs = 65_000L,
            durationMs = 300_000L,
            speed = 1.25f,
            danmakuEnabled = true,
            aid = 170001L,
            bvid = "BV17x411w7KC",
            cid = 279786L,
            title = "测试视频"
        )

        override fun onCastPlay(request: CastPlayRequest) { lastPlay = request }
        override fun onCastPause() { paused++ }
        override fun onCastResume() { resumed++ }
        override fun onCastSeek(positionMs: Long) { lastSeekMs = positionMs }
        override fun onCastStop() { stopped++ }
        override fun onCastSetSpeed(speed: Float) { lastSpeed = speed }
        override fun onCastSetDanmaku(enabled: Boolean) { lastDanmaku = enabled }
        override fun onCastSetQuality(qn: Int) { lastQuality = qn }
        override fun getCastPlaybackState(): CastPlaybackState = playbackState
    }

    private fun createDispatcher(
        bridge: FakeBridge,
        volumeBox: IntArray = intArrayOf(60)
    ): CastCommandDispatcher = CastCommandDispatcher(
        bridgeProvider = { bridge },
        dispatchOnMain = { it() },
        getVolumePercent = { volumeBox[0] },
        setVolumePercent = { volumeBox[0] = it }
    )

    @Test
    fun nvaCommands_dispatchPlaybackAndVolumeControls() {
        val bridge = FakeBridge()
        val volume = intArrayOf(40)
        val dispatcher = createDispatcher(bridge, volume)

        val playResp = dispatcher.handleNvaCommand(
            "Play",
            """{"bvid":"BV17x411w7KC","cid":279786,"startPos":42,"title":"投屏测试"}""",
            "192.168.1.5"
        )
        assertEquals(0, JsonParser.parseString(playResp).asJsonObject.get("code").asInt)
        assertNotNull(bridge.lastPlay)
        assertEquals("BV17x411w7KC", bridge.lastPlay?.bvid)
        assertEquals(42L, bridge.lastPlay?.startPosSec)

        dispatcher.handleNvaCommand("Pause", "{}", "192.168.1.5")
        dispatcher.handleNvaCommand("Resume", "{}", "192.168.1.5")
        dispatcher.handleNvaCommand("Stop", "{}", "192.168.1.5")
        dispatcher.handleNvaCommand("Seek", """{"position":125}""", "192.168.1.5")
        dispatcher.handleNvaCommand("SetPlaySpeed", """{"speed":1.5}""", "192.168.1.5")
        dispatcher.handleNvaCommand("SetDanmaku", """{"switch":false}""", "192.168.1.5")
        dispatcher.handleNvaCommand("SetQuality", """{"qn":112}""", "192.168.1.5")
        dispatcher.handleNvaCommand("SetVolume", """{"volume":85}""", "192.168.1.5")

        assertEquals(1, bridge.paused)
        assertEquals(1, bridge.resumed)
        assertEquals(1, bridge.stopped)
        assertEquals(125_000L, bridge.lastSeekMs)
        assertEquals(1.5f, bridge.lastSpeed)
        assertEquals(false, bridge.lastDanmaku)
        assertEquals(112, bridge.lastQuality)
        assertEquals(85, volume[0])

        val statusJson = JsonParser.parseString(
            dispatcher.handleNvaCommand("GetPlayStatus", "{}", "192.168.1.5")
        ).asJsonObject
        assertEquals(65L, statusJson.get("position").asLong)
        assertEquals(300L, statusJson.get("duration").asLong)
        assertEquals(85, statusJson.get("volume").asInt)
        assertEquals("BV17x411w7KC", statusJson.get("bvid").asString)
    }

    @Test
    fun soapActions_handleSetUriSeekAndPositionInfo() {
        val bridge = FakeBridge()
        val volume = intArrayOf(50)
        val dispatcher = createDispatcher(bridge, volume)

        val setUriBody = """
            <s:Envelope><s:Body>
            <u:SetAVTransportURI>
              <CurrentURI>https://www.bilibili.com/video/BV17x411w7KC?cid=279786</CurrentURI>
              <CurrentURIMetaData>&lt;dc:title&gt;DLNA标题&lt;/dc:title&gt;</CurrentURIMetaData>
            </u:SetAVTransportURI>
            </s:Body></s:Envelope>
        """.trimIndent()
        dispatcher.handleSoapAction("/AVTransport/control", "${CastXmlTemplates.SERVICE_AV_TRANSPORT}#SetAVTransportURI", setUriBody, "192.168.1.8")

        assertEquals("BV17x411w7KC", bridge.lastPlay?.bvid)
        assertEquals(279786L, bridge.lastPlay?.cid)
        assertEquals("DLNA标题", bridge.lastPlay?.title)
        assertTrue(dispatcher.lastCastUri.contains("BV17x411w7KC"))

        val seekBody = "<u:Seek><Target>00:01:30</Target></u:Seek>"
        dispatcher.handleSoapAction("/AVTransport/control", "${CastXmlTemplates.SERVICE_AV_TRANSPORT}#Seek", seekBody, "192.168.1.8")
        assertEquals(90_000L, bridge.lastSeekMs)

        val posResp = dispatcher.handleSoapAction("/AVTransport/control", "${CastXmlTemplates.SERVICE_AV_TRANSPORT}#GetPositionInfo", "", "192.168.1.8")
        assertTrue(posResp.contains("<RelTime>00:01:05</RelTime>"))
        assertTrue(posResp.contains("<TrackDuration>00:05:00</TrackDuration>"))

        val volBody = "<u:SetVolume><DesiredVolume>72</DesiredVolume></u:SetVolume>"
        dispatcher.handleSoapAction("/RenderingControl/control", "${CastXmlTemplates.SERVICE_RENDERING}#SetVolume", volBody, "192.168.1.8")
        assertEquals(72, volume[0])
    }

    @Test
    fun soapNirvanaMessage_routesNestedJsonToNvaHandler() {
        val bridge = FakeBridge()
        val dispatcher = createDispatcher(bridge)
        val body = """<Message>{&quot;action&quot;:&quot;Pause&quot;}</Message>"""
        val resp = dispatcher.handleSoapAction(
            "/NirvanaControl/control",
            "${CastXmlTemplates.SERVICE_NIRVANA}#SendMessage",
            body,
            "192.168.1.9"
        )
        assertEquals(1, bridge.paused)
        assertTrue(resp.contains("<Result>"))
    }
}
