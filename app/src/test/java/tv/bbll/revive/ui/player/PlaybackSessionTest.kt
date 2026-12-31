package tv.bbll.revive.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.model.video.detail.VideoDetailModel
import tv.bbll.revive.network.response.BaseResponse

class PlaybackSessionTest {
    private val a = PlaybackMedia(aid = 1, cid = 101, epId = 11)
    private val b = PlaybackMedia(aid = 2, cid = 202, epId = 22)
    private val c = PlaybackMedia(aid = 3, cid = 303, epId = 33)

    @Test fun qualityChangeCanFailOrBeSupersededWithoutReplacingThePlayingEpisode() {
        val session = PlaybackSession()
        val first = session.begin(a)
        session.activate(first) {}
        val unavailable = session.reload(SourceChoice(120))!!
        assertEquals(120, unavailable.choice.quality)
        assertTrue(session.fail(unavailable))
        assertSame(first, session.active)
        assertTrue(session.accepts(first))
        val delayed = session.reload(SourceChoice(64))!!
        val next = session.begin(b)
        assertFalse(session.activate(delayed) { error("Stale quality response") })
        assertNull(next.choice.quality)
        assertTrue(session.activate(next) {})
    }

    @Test fun changingAudioDuringAQualitySwitchKeepsTheQualityAndAcceptsLateDetails() {
        val session = PlaybackSession()
        val original = session.begin(a, 90_000L)
        session.activate(original) {}
        val quality = session.reload(SourceChoice(64))!!
        assertTrue(session.accepts(original))
        val audio = session.reload(session.currentChoice.copy(audioId = 30280))!!
        assertTrue(audio.isReload)
        assertEquals(64, audio.choice.quality)
        assertFalse(session.activate(quality) { error("Superseded stream") })
        assertTrue(session.activate(audio) {})
        assertTrue(session.accepts(original))
        assertSame(original, session.active)
        assertEquals(SourceChoice(64, 30280), original.choice)
        val failed = session.reload(SourceChoice(120, 30250))!!
        session.fail(failed)
        assertEquals(SourceChoice(64, 30280), session.currentChoice)
        val codecReload = session.reload()!!
        assertEquals(SourceChoice(64, 30280), codecReload.choice)
        session.activate(codecReload) {}
        val automatic = session.reload(session.currentChoice.copy(quality = null))!!
        session.activate(automatic) {}
        assertEquals(SourceChoice(audioId = 30280), original.choice)
        val next = session.begin(b)
        assertEquals(SourceChoice(), next.choice)
        session.activate(next) {}
        assertNull(session.pending)
    }

    @Test fun endingCancelsOnlyReloadsAndProtectsAnExplicitEpisodeSelection() {
        val session = PlaybackSession()
        session.activate(session.begin(a)) {}
        val quality = session.reload(SourceChoice(120))!!
        session.onPlaybackEnded()
        assertNull(session.pending)
        assertFalse(session.activate(quality) { error("Playback already ended") })
        val episode = session.begin(b, 30_000L)
        session.onPlaybackEnded()
        assertNull(session.reload(SourceChoice(80)))
        assertSame(episode, session.pending)
    }

    @Test
    fun progressBelongsToOldEpisodeThroughTimeoutFailureAndSourceReplacement() {
        val session = PlaybackSession()
        session.activate(session.begin(a)) {}
        val first = session.begin(b)
        assertEquals(b, session.pending?.media)
        assertEquals(a, session.active?.media)
        assertTrue(session.fail(first))
        assertEquals(a, session.displayed?.media)
        assertFalse(session.activate(first) { error("Failed selection must not replace A") })
        val retry = session.begin(b)
        assertFalse(session.accepts(first))
        assertTrue(session.activate(retry) {
            assertEquals(101L, session.active?.media?.cid)
        })
        assertEquals(202L, session.active?.media?.cid)
        assertNull(session.pending)
    }

    @Test
    fun latestSelectionOwnsMetadataPlaybackAndErrorsEvenForTheSameEpisode() {
        val session = PlaybackSession()
        session.activate(session.begin(a)) {}
        val old = session.begin(b, 300_000L)
        val firstC = session.begin(c)
        val newC = session.begin(c, 42_000L)
        val applied = mutableListOf<Long>()
        for (response in listOf(newC, firstC, old)) {
            session.activate(response) { applied.add(response.resumeMs) }
        }
        assertEquals(listOf(42_000L), applied)
        assertFalse(session.accepts(old))
        assertFalse(session.accepts(firstC))
        assertFalse(session.fail(old))
        assertSame(newC, session.active)
        assertTrue(session.accepts(newC))
        session.clear()
        assertFalse(session.accepts(newC))
        assertNull(session.active)
    }

    @Test
    fun emptyInvalidAndRejectedDetailResponsesEachDeliverExactlyOneError() {
        val valid = VideoDetailModel().apply { view = VideoModel() }
        val rejected = BaseResponse<VideoDetailModel>().apply {
            code = -404
            message = "稿件不存在"
            data = valid
        }
        val missingView = BaseResponse<VideoDetailModel>().apply { data = VideoDetailModel() }
        val ok = BaseResponse<VideoDetailModel>().apply { data = valid }
        val results = mutableListOf<VideoDetailModel>()
        val errors = mutableListOf<String>()
        for (response in listOf(null, BaseResponse<VideoDetailModel>(), missingView, rejected, ok)) {
            PlayerStreamLoader.deliverDetail(response, { results.add(it) }, { errors.add(it) })
        }
        assertEquals(listOf(valid), results)
        assertEquals(4, errors.size)
        assertTrue(errors.last().contains("稿件不存在"))
    }
}
