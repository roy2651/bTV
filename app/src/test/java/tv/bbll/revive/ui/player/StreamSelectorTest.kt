package tv.bbll.revive.ui.player

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import tv.bbll.revive.model.player.PlayInfoModel

internal val capableTv = VodDevice(3840, dolbyVision = true, hdr = true,
    videoSupport = { VideoSupport.HARDWARE }, audioSupport = { true })

class StreamSelectorTest {
    private fun info(json: String) = Gson().fromJson(json, PlayInfoModel::class.java)

    private fun select(
        data: PlayInfoModel,
        choice: SourceChoice = SourceChoice(),
        device: VodDevice = capableTv,
        codec: String = "HEVC"
    ) = StreamSelector.select(data, choice, codec, device)

    @Test fun codecPreferenceAppliesWithinTheBestAvailableTier() {
        val data = info("""{"dash":{"video":[
            {"id":80,"codecid":7,"baseUrl":"v1"},{"id":80,"codecid":12,"baseUrl":"v2"},
            {"id":80,"codecid":13,"baseUrl":"v3"},{"id":64,"codecid":7,"baseUrl":"v4"}
        ]}}""")
        assertEquals(13, select(data, codec = "AV1")?.video?.codecid)
        assertEquals(7, select(data, SourceChoice(80), codec = "AVC")?.video?.codecid)
        assertEquals(7, select(data, SourceChoice(64))?.video?.codecid)
        val noHevc = capableTv.copy(videoSupport = {
            if (it.codecid == 12) VideoSupport.NONE else VideoSupport.HARDWARE
        })
        assertEquals(80, select(data, device = noHevc)?.quality)
        assertFalse(80 in select(data, device = noHevc)!!.unsupportedQualities)
    }

    @Test fun advertisedPremiumTiersCannotRaiseAccountLimits() {
        val data = info("""{"quality":126,"accept_quality":[126,120,80,64],
            "dash":{"video":[null,{"id":120,"baseUrl":" "},{"id":80,"backupUrl":["hd"]},
                {"id":64,"baseUrl":"sd"}],"dolby":{"type":2,"audio":null},"flac":{"display":true}}}""")
        val full = select(data)!!
        assertEquals(80, full.quality)
        assertEquals(emptyList<AudioTrack>(), full.audioTracks)
        assertNull(select(data, SourceChoice(120)))
    }

    @Test fun highestQualityRequiresBothDisplayAndDecoderSupport() {
        val data = info("""{"dash":{"video":[
            {"id":127,"base_url":"8k"},{"id":126,"base_url":"dv","width":3840,"height":1600},
            {"id":125,"base_url":"hdr"},{"id":120,"base_url":"uhd","frameRate":"60000/1001"},
            {"id":116,"base_url":"fps"},{"id":80,"base_url":"hd"}
        ]}}""")
        assertEquals(127, select(data, device = capableTv.copy(displayWidth = 7680))?.quality)
        assertEquals(126, select(data)?.quality)
        val noDolby = capableTv.copy(dolbyVision = false)
        assertEquals(125, select(data, device = noDolby)?.quality)
        val sdr = noDolby.copy(hdr = false)
        assertEquals(120, select(data, device = sdr)?.quality)
        assertEquals("60000/1001", select(data, device = sdr)?.video?.frame_rate)
        assertNull(select(data, SourceChoice(126), sdr))
        assertEquals(116, select(data, device = sdr.copy(displayWidth = 1920))?.quality)
        val limited = sdr.copy(videoSupport = { if (it.id > 80) VideoSupport.NONE else VideoSupport.HARDWARE })
        assertEquals(80, select(data, device = limited)?.quality)
        assertNull(select(data, SourceChoice(120), limited))
    }

    @Test fun invalidAndDuplicateAudioTracksAreExcluded() {
        val data = info("""{"dash":{"video":[{"id":80,"base_url":"v"}],
            "audio":[null,{"id":30280,"baseUrl":" "},{"id":30232,"backup_url":[null,"132"]},
                {"id":30232,"baseUrl":"another"}],
            "dolby":{"audio":[null,{"id":30250}]},"flac":{"audio":{"id":30251,"base_url":null}}
        }}""")
        val streams = select(data)!!
        assertEquals(listOf(30232), streams.audioTracks.map { it.id })
        assertEquals("AAC 132K", streams.audio?.label)
        assertNull(select(data, SourceChoice(audioId = 30250)))
    }

    @Test fun manualAudioIsIndependentAndAutomaticAudioFallsBackToPlayableTracks() {
        val data = info("""{"dash":{
            "video":[{"id":120,"baseUrl":"v"},{"id":80,"baseUrl":"s"}],
            "audio":[{"id":30216,"bandwidth":64000,"baseUrl":"64"},
                     {"id":30232,"bandwidth":132000,"baseUrl":"132"},
                     {"id":30280,"bandwidth":192000,"baseUrl":"192"}],
            "dolby":{"type":2,"audio":[{"id":30250,"codecs":"ec+3","baseUrl":"d"}]},
            "flac":{"display":true,"audio":{"id":30251,"baseUrl":"f"}}
        }}""")
        assertEquals("杜比全景声", select(data)?.audio?.label)
        for (id in listOf(30250, 30251, 30280, 30232, 30216)) {
            val manual = select(data, SourceChoice(80, id))!!
            assertEquals(id, manual.audio?.id)
            assertEquals(80, manual.quality)
        }
        val lossless = capableTv.copy(audioSupport = { it == AudioKind.AAC || it == AudioKind.FLAC })
        assertEquals(30251, select(data, device = lossless)?.audio?.id)
        val stereo = capableTv.copy(audioSupport = { it == AudioKind.AAC })
        assertEquals(30280, select(data, device = stereo)?.audio?.id)
        assertNull(select(data, SourceChoice(audioId = 30251), stereo))
    }

    @Test fun eac3IsNotAdvertisedAsAtmosAndAlwaysRequiresAudioSupport() {
        val data = info("""{"dash":{"video":[{"id":80,"baseUrl":"v"}],
            "dolby":{"type":2,"audio":[{"id":30250,"codecs":"ec-3","baseUrl":"d"}]},
            "audio":[{"id":30250,"baseUrl":"dup"},{"id":30280,"baseUrl":"aac"}]}}""")
        assertEquals("杜比音频", select(data)?.audio?.label)
        val stereo = capableTv.copy(audioSupport = { it == AudioKind.AAC })
        assertEquals(30280, select(data, device = stereo)?.audio?.id)
        assertNull(select(data, SourceChoice(audioId = 30250), stereo))
    }

    @Test fun singleUrlShowsOnlyActualQualityWithNoInventedAudio() {
        val data = info("""{"quality":32,"durl":[{"url":"sd"}],"accept_quality":[120,80,32]}""")
        assertEquals(32, select(data)?.quality)
        assertNull(select(data)?.audio)
        assertNull(select(data, SourceChoice(120)))
        assertNull(select(data, SourceChoice(audioId = 30280)))
    }
}
