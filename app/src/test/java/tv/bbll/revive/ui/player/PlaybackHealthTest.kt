package tv.bbll.revive.ui.player

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import tv.bbll.revive.model.player.PlayInfoModel

class PlaybackHealthTest {
    private val logic = AdaptiveQuality()
    private fun tick(t: Int, low: Boolean = true, auto: Boolean = true) =
        logic.step(t * 1000L, if (low) 200 else 21500, if (low) 900 else 4800, 1000, 2000, low, auto)

    @Test fun starvationRequiresSeveralSamplesWithCooldown() {
        assertEquals(0, tick(9))
        assertEquals(0, tick(10))
        assertEquals(-1, tick(11))
        assertEquals(0, tick(12))
    }

    @Test fun manualQualityNeverSwitches() {
        for (s in 1..100) assertEquals(0, tick(s, s <= 50, false))
    }

    @Test fun sustainedHeadroomPermitsOneUpgrade() {
        assertEquals(listOf(45), (1..60).filter { tick(it, false) == 1 })
    }

    @Test fun pairedVideoAudioFallbackDoesNotLoseSignedParameters() {
        val data = Gson().fromJson("""{"dash":{"video":[{"id":80,"baseUrl":"https://v1.test/v?sign=123",
            "backupUrl":["https://v2.test/v"]}],"audio":[{"id":30280,"baseUrl":"https://a1.test/a",
            "backupUrl":["https://a2.test/a"]}]}}""", PlayInfoModel::class.java)
        val order = LineOrder()
        val streams = StreamSelector.select(data, SourceChoice(), "HEVC", capableTv)!!
        val routes = order.routes(data, streams)
        assertEquals(4, routes.size)
        assertTrue(routes.any { it.video.endsWith("?sign=123") })
        assertNotEquals(routes.first().video, routes[1].video)
        assertNotEquals(routes.first().audio, routes[1].audio)
        order.failed(routes.first().video)
        assertNotEquals(routes.first().video, order.routes(data, streams).first().video)
    }

    @Test fun unconfirmedAudioAndFramesGetNoBadge() {
        val data = Gson().fromJson("""{"accept_quality":[126,120,116,80],"dash":{"flac":{"display":true},
            "video":[{"id":80,"frame_rate":"30","baseUrl":"v"}]}}""", PlayInfoModel::class.java)
        assertEquals(listOf("4K","杜比视界"), data.specs())
        assertEquals(80, StreamSelector.select(data, SourceChoice(), "AVC", capableTv)?.quality)
    }
}
