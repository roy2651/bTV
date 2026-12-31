package tv.bbll.revive.ui.player

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import tv.bbll.revive.model.player.PlayInfoModel
import tv.bbll.revive.ui.player.OutputPolicy.Mode

class OutputPolicyTest {
    private val normal = Mode(1, 3840, 2160, 60f)
    private val film = normal.copy(id = 2, hz = 24f)
    private val fractional = normal.copy(id = 3, hz = 23.976f)

    @Test fun disambiguateFilmAndNtscRates() {
        val modes = listOf(normal, film, fractional)
        assertEquals(film, OutputPolicy.match(24f, normal, modes))
        assertEquals(fractional, OutputPolicy.match(24000f / 1001, normal, modes))
        assertNull(OutputPolicy.match(29.97f, normal, modes))
    }

    @Test fun stayOnCompatibleRefreshRates() {
        assertEquals(normal, OutputPolicy.match(30f, normal, listOf(normal.copy(id = 4, hz = 120f))))
        val fast = normal.copy(id = 4, hz = 120f)
        assertEquals(fast, OutputPolicy.match(24f, normal, listOf(film, fast)))
        assertEquals(fast, OutputPolicy.match(24f, fast, listOf(film)))
    }

    @Test fun neverDownscaleOrUseInvalidRates() {
        assertNull(OutputPolicy.match(24f, normal, listOf(film.copy(width = 1920, height = 1080))))
        assertNull(OutputPolicy.match(25f, normal, listOf(normal, film)))
        assertNull(OutputPolicy.match(Float.NaN, normal, listOf(normal)))
        assertNull(OutputPolicy.match(0f, normal, listOf(normal)))
    }

    @Test fun handlesDashMetadata() {
        assertEquals(59.94f, OutputPolicy.frameRate("60000/1001")!!, .001f)
        assertEquals(24f, OutputPolicy.frameRate("24"))
        listOf(null, "", "NaN", "24/0", "1/2/3", "120/", "0", "-30", "500")
            .forEach { assertNull(OutputPolicy.frameRate(it)) }
    }

    @Test fun positiveAudioDelayAdvancesVideoClockAndRespectsPlaybackSpeed() {
        assertEquals(1_100_000L, OutputPolicy.videoClock(1_000_000, 100, 1f))
        assertEquals(800_000L, OutputPolicy.videoClock(1_000_000, -100, 2f))
        assertEquals(1_000_000L, OutputPolicy.videoClock(1_000_000, 0, 2f))
        assertEquals(1_500_000L, OutputPolicy.videoClock(1_000_000, 999, 1f))
        assertEquals("声音提前 20 ms", OutputPolicy.delayLabel(-20))
        assertEquals("声音延后 100 ms", OutputPolicy.delayLabel(100))
    }

    @Test fun automaticProfilesCanAlwaysBeOverridden() {
        assertEquals(DecoderProfile.STANDARD, DecoderProfile.resolve(0, "AOSP"))
        assertEquals(DecoderProfile.TV, DecoderProfile.resolve(0, "FFALCON"))
        assertEquals(DecoderProfile.TV, DecoderProfile.resolve(0, "TCL TV"))
        assertEquals(DecoderProfile.PROJECTOR, DecoderProfile.resolve(0, "JMGO N1S 4K"))
        assertEquals(DecoderProfile.PROJECTOR, DecoderProfile.resolve(0, "坚果"))
        assertEquals(DecoderProfile.STANDARD, DecoderProfile.resolve(1, "FFALCON"))
        assertEquals(DecoderProfile.TV, DecoderProfile.resolve(2, "Unknown"))
        assertEquals(DecoderProfile.PROJECTOR, DecoderProfile.resolve(3, "TCL"))
    }

    private val data = Gson().fromJson("""{"dash":{"video":[
        {"id":120,"codecid":13,"baseUrl":"av1"},
        {"id":80,"codecid":7,"baseUrl":"avc"},
        {"id":80,"codecid":12,"baseUrl":"hevc"}]}}""", PlayInfoModel::class.java)

    @Test fun highResolutionHardwareBiasDoesNotBlockManualSelection() {
        val tv = capableTv.copy(profile = DecoderProfile.TV, videoSupport = {
            if (it.id == 120) VideoSupport.SOFTWARE else VideoSupport.HARDWARE
        })
        assertEquals(80, StreamSelector.select(data, SourceChoice(), "AVC", tv)?.quality)
        assertEquals(120, StreamSelector.select(data, SourceChoice(120), "AVC", tv)?.quality)
        assertEquals(120, StreamSelector.select(data, SourceChoice(), "AVC", capableTv)?.quality)
    }

    @Test fun audioFallbackKeepsThePictureAndDoesNotLoop() {
        val info = Gson().fromJson("""{"dash":{"video":[{"id":120,"codecid":12,"baseUrl":"v"}],
            "audio":[{"id":30280,"baseUrl":"aac"}],"dolby":{"audio":[{"id":30250,"baseUrl":"dd"}]}}}""",
            PlayInfoModel::class.java)
        val current = StreamSelector.select(info, SourceChoice(), "HEVC", capableTv)!!
        val retry = StreamSelector.aacFallback(current)!!
        assertSame(current.video, retry.video)
        assertEquals(30280, retry.audio?.id)
        assertNull(StreamSelector.aacFallback(retry))
        assertNull(StreamSelector.aacFallback(current.copy(audioTracks = listOf(current.audio!!))))
    }

    @Test fun projectorCanRetrySameTierInDifferentHardwareCodec() {
        val device = capableTv.copy(profile = DecoderProfile.PROJECTOR)
        val active = StreamSelector.select(data, SourceChoice(80), "AVC", device)!!
        val fallback = StreamSelector.fallback(active, StreamSelector.compatibilityOptions(data, active, device))
        assertEquals(12, fallback?.video?.codecid)
        assertEquals(80, fallback?.quality)
    }
}
