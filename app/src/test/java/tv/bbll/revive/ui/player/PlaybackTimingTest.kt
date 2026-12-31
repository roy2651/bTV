package tv.bbll.revive.ui.player

import com.google.gson.Gson
import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test
import tv.bbll.revive.fix.SkipSegment
import tv.bbll.revive.model.player.PlayInfoModel

class PlaybackTimingTest {
    @Test fun shortPressCommitsOneSeekAndHoldNeverSeeks() {
        val key = RightPress()
        assertTrue(key.start())
        assertFalse(key.start())
        assertTrue(key.finish(false))
        assertFalse(key.finish(false))
        assertFalse(key.hold())
        key.start()
        assertTrue(key.hold())
        assertFalse(key.hold())
        assertFalse(key.finish(false))
        assertFalse(key.boosted)
    }

    @Test fun focusLossAndCancelledKeyUpRestoreSpeedWithoutSeeking() {
        val key = RightPress()
        key.start()
        assertFalse(key.finish(true))
        assertFalse(key.hold())
        key.start()
        key.hold()
        assertFalse(key.finish(true))
        assertFalse(key.pressed || key.boosted)
    }

    @Test fun countdownOnlyAdvancesWhileVisible() {
        val time = VisibleCountdown(3000)
        assertEquals(3, time.tick(0))
        time.tick(500)
        assertEquals(2, time.tick(1000))
        time.pause()
        assertEquals(2, time.tick(60_000))
        assertEquals(2, time.tick(90_000))
        assertEquals(1, time.tick(90_500))
        time.tick(91_000)
        assertEquals(0, time.tick(91_500))
    }

    @Test fun queueCannotStartBeforeEndEvenIfPlaybackSlowsDown() {
        val next = NextUp()
        var started = 0
        var resolved = 0
        fun update(now: Long, remaining: Long, ended: Boolean) =
            next.tick(now, remaining, 2f, ended) {
                resolved++
                NextUp.Plan("下一集") { started++ }
            }
        assertNull(update(0, 11_000, false))
        assertEquals(5, update(500, 10_000, false))
        for (index in 2L..12L) update(index * 500, 500, false)
        assertEquals(0, started)
        assertNull(update(6500, 0, true))
        assertNull(update(7000, 0, true))
        assertEquals(1, started)
        assertEquals(1, resolved)
    }

    @Test fun directJumpToEndStillGivesFiveSecondsToCancel() {
        val next = NextUp()
        var started = 0
        fun update(now: Long) = next.tick(now, 0, 1f, true) { NextUp.Plan("P2") { started++ } }
        assertEquals(5, update(0))
        for (i in 1L..9L) update(i * 500)
        assertEquals(0, started)
        next.cancel()
        assertNull(update(5_000))
        assertEquals(0, started)
        next.reset()
        for (i in 0L..10L) update(i * 500)
        assertEquals(1, started)
    }

    @Test fun rewindClearsOldTitleAndMissingNextDoesNotStartTimer() {
        val next = NextUp()
        assertNull(next.tick(0, 3000, 1f, false) { null })
        assertEquals(5, next.tick(500, 2500, 1f, false) { NextUp.Plan("A") {} })
        assertNull(next.tick(1000, 60_000, 1f, false) { error("must not resolve early") })
        assertNull(next.plan)
        assertEquals(5, next.tick(1500, 4000, 1f, false) { NextUp.Plan("B") {} })
        assertEquals("B", next.plan?.title)
    }

    @Test fun explicitMarkersAreMergedWithoutDuplicatingTheOpening() {
        val info = Gson().fromJson("""{"clipInfoList":[null,{"clip_type":"CLIP_TYPE_OP","start":0,"end":55}]}""",
            PlayInfoModel::class.java)
        val markers = SkipClipController.markers(info.getClip_info_list(),
            JsonParser.parseString("""{"op":[2,50],"ed":{"start":900,"end":965}}"""))
        assertEquals(listOf(55.0, 965.0), markers.map { it.end })
        assertTrue(SkipClipController.markers(null, JsonParser.parseString(
            """{"op":[0,"oops"],"ed":{"start":99,"end":null}}""")).isEmpty())
    }

    @Test fun skippingDoesNotUseInvalidTimesOrJumpOverAnEntireVideo() {
        val type = SkipClipController.TYPE_OP
        assertFalse(SkipClipController.isSupported(SkipSegment(type, -5.0, 2.0)))
        assertFalse(SkipClipController.isSupported(SkipSegment(type, Double.NaN, 60.0)))
        assertFalse(SkipClipController.isSupported(SkipSegment(type, 0.0, Double.POSITIVE_INFINITY)))
        assertNull(SkipClipController.findEligibleSegment(listOf(SkipSegment(type, 0.0, 60.0)), 0, 60_000))
        assertNull(SkipClipController.findEligibleSegment(listOf(null, SkipSegment(type, 1.0, Double.NaN)), 5000, 60_000))
    }

    @Test fun skippedOrCancelledMarkersStayHandledUntilNewSource() {
        val skip = SkipClipController()
        val clips = listOf(SkipSegment(SkipClipController.TYPE_OP, 0.0, 90.0))
        skip.bind(clips, null)
        assertEquals(3, skip.tick(1000, 200_000, 0))
        assertTrue(skip.cancel())
        skip.bind(clips, null)
        assertNull(skip.tick(2000, 200_000, 1000))
        skip.reset()
        skip.bind(clips, null)
        assertEquals(3, skip.tick(2000, 200_000, 1000))
        assertEquals(90_000L, skip.takeTarget(2100, 200_000))
        assertNull(skip.tick(2200, 200_000, 1200))
    }

    @Test fun pausingOrSeekingCannotCauseDelayedSkips() {
        val skip = SkipClipController()
        skip.bind(null, JsonParser.parseString("""{"op":[10,80]}"""))
        skip.tick(12_000, 200_000, 0)
        skip.suspendPrompt()
        assertNull(skip.takeTarget(12_000, 200_000))
        assertEquals(3, skip.tick(12_000, 200_000, 9000))
        assertNull(skip.takeTarget(100_000, 200_000))
    }

    @Test fun lowMemoryAndLiveUseSmallerBufferBudgets() {
        val vod = BufferPlan.forDevice(false, false)
        val small = BufferPlan.forDevice(false, true)
        val live = BufferPlan.forDevice(true, false)
        assertTrue(small.targetMiB < vod.targetMiB)
        assertTrue(live.maxMs < vod.maxMs)
        for (p in listOf(vod, small, live, BufferPlan.forDevice(true, true))) {
            assertTrue(p.startMs in 1..p.resumeMs && p.resumeMs <= p.minMs && p.minMs <= p.maxMs)
        }
    }

    @Test fun danmakuWindowDoesNotGrowWithTimeAndAllowsSeekingBack() {
        val keys = sortedSetOf<Int>()
        for (position in (1..120).toList() + listOf(5, 4, 80)) {
            keys.retainAll(PlayerDanmakuController.segmentWindow(position))
            keys += position
            if (position < 120) keys += position + 1
            assertTrue(keys.size <= 3)
            assertTrue(keys.all { kotlin.math.abs(it - position) <= 1 })
        }
        assertEquals(1..2, PlayerDanmakuController.segmentWindow(1))
        assertEquals(119..120, PlayerDanmakuController.segmentWindow(120))
    }
}
