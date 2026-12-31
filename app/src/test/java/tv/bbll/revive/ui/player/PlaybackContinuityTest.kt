package tv.bbll.revive.ui.player

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import tv.bbll.revive.model.WatchEntry
import tv.bbll.revive.model.mergedProgress
import tv.bbll.revive.model.player.PlayInfoModel
import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.model.video.HistoryVideoModel
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.network.LivePlaybackParser
import tv.bbll.revive.ui.adapter.FeedEntryId
import tv.bbll.revive.ui.adapter.MediaCardMapper

class PlaybackContinuityTest {
    private val gson = Gson()
    private val part = WatchEntry(11, "BV123", 77, position = 51, duration = 100, time = 22)
    private fun history(json: String) = MediaCardMapper.fromHistory(gson.fromJson(json, HistoryVideoModel::class.java))

    @Test fun cloudSyncPreservesEpisodeIdentityAndLocalProgressOnTies() {
        val local = part.copy(season = 42, ep = 8, cover = "poster")
        val cloud = WatchEntry(ep = 8, time = local.time, position = 17)
        assertEquals(local, mergedProgress(listOf(local), listOf(cloud)).single())
        val newer = mergedProgress(listOf(local), listOf(cloud.copy(time = 50))).single()
        assertEquals(local.copy(position = 17, time = 50), newer)
        assertEquals(60L, mergedProgress(listOf(local), listOf(local.copy(position = 60)), localWrite = true).single().resume)
    }

    @Test fun unknownPartFromCloudCannotHideAValidResumePoint() {
        assertEquals(listOf(part), mergedProgress(listOf(part), listOf(part.copy(cid = 0, time = 30))))
    }

    @Test fun watchLaterBulkRemovalRequiresAnUnambiguousCompletedUpload() {
        fun later(fields: String) = MediaCardMapper.fromWatchLater(gson.fromJson(
            """{"aid":11,"cid":77,$fields}""", VideoModel::class.java))
        val finished = listOf(part.copy(position = -1))
        val completed = later(""""progress":-1,"videos":1""")
        assertTrue(completed.canClearFromLater(emptyList()))
        assertTrue(completed.canClearFromLater(finished))
        assertFalse(completed.canClearFromLater(listOf(part)))
        assertFalse(later(""""progress":15,"videos":1""").canClearFromLater(finished))
        assertFalse(later(""""progress":-1,"videos":2""").canClearFromLater(finished))
        assertFalse(later(""""progress":-1,"videos":1,"pages":[{"cid":77},{"cid":78}]""").canClearFromLater(finished))
        assertFalse(later(""""progress":-1""").canClearFromLater(finished))
    }

    @Test fun historyUsesTheMatchingPartAndRespectsNewerCloudProgress() {
        val card = history("""{"history":{"business":"archive","oid":11,"cid":77},"progress":30,"duration":60,"view_at":24}""")
        val other = part.copy(cid = 88, time = 55)
        assertEquals(50, card.progressPercent)
        assertNull(card.progressEntry(listOf(other, part)))
        val recent = part.copy(time = 33)
        assertEquals(recent, card.progressEntry(listOf(other, recent)))
    }

    @Test fun pgcHistoryStaysOnOneEpisodeWhileFollowingShowsTheLatest() {
        val card = history("""{"history":{"business":"pgc","oid":14,"epid":28},"progress":31,"view_at":15}""")
        assertEquals(14L, card.seasonId)
        val recent = WatchEntry(ep = 29, season = 14, time = 31, position = 45)
        val previous = recent.copy(ep = 28, time = 20, position = 35)
        val entries = listOf(recent, previous)
        assertEquals(previous, card.progressEntry(entries))
        val following = card.copy(feedId = FeedEntryId.Following(14L))
        assertEquals(recent, following.progressEntry(entries))
    }

    @Test fun decoderRecoveryUsesCurrentTierAfterAdaptiveChange() {
        val data = gson.fromJson("""{"dash":{"video":[
            {"id":120,"codecid":7,"baseUrl":"high"},{"id":80,"codecid":7,"baseUrl":"hd"},
            {"id":64,"codecid":7,"baseUrl":"low"}]}}""", PlayInfoModel::class.java)
        fun select(q: Int) = StreamSelector.select(data, SourceChoice(q), "AVC", capableTv)!!
        val options = StreamSelector.compatibilityOptions(data, select(120), capableTv)
        assertEquals(64, StreamSelector.fallback(select(80), options)?.quality)
        assertNull(StreamSelector.fallback(select(64), options))
    }

    @Test fun decoderRecoveryCanChooseSoftwareAvcOverFailedHardwareHevc() {
        val data = gson.fromJson("""{"dash":{"video":[
            {"id":80,"codecid":7,"baseUrl":"v1"},{"id":80,"codecid":12,"baseUrl":"v2"}],
            "audio":[{"id":30280,"baseUrl":"aac"}],"dolby":{"audio":[{"id":30250,"baseUrl":"eac"}]}}}""", PlayInfoModel::class.java)
        val tv = capableTv.copy(videoSupport = { if (it.codecid == 7) VideoSupport.SOFTWARE else VideoSupport.HARDWARE })
        val first = StreamSelector.select(data, SourceChoice(), "HEVC", tv)!!
        val next = StreamSelector.fallback(first, StreamSelector.compatibilityOptions(data, first, tv))
        assertEquals(12, first.video?.codecid)
        assertEquals(7, next?.video?.codecid)
        assertEquals(30280, next?.audio?.id)
    }

    @Test fun normalContinuationSkipsTrailersEvenInsideTheMainEpisodeArray() {
        val detail = gson.fromJson(
            """{"episodes":[{"id":1},{"id":2,"badge":"预告"},{"id":3},{"id":4,"badge":"花絮"}]}""",
            EpisodesDetailModel::class.java
        )
        val context = ContinuationPlanner.CurrentContext(epId = 1L, seasonId = 12L, pgcDetail = detail)
        val next = ContinuationPlanner.resolveAdjacent(context, 1, false) as ContinuationPlanner.NextAction.PlayPgcEpisode
        assertEquals(3L, next.epId)
        assertEquals(4, ContinuationPlanner.pgcEpisodes(detail, 12, true).size)
    }

    @Test fun onlyTransientLiveFailuresCanRetry() {
        fun parse(json: String) = LivePlaybackParser.parse(json, 10).retryable
        assertTrue(parse("""{"code":-500}"""))
        assertTrue(LivePlaybackParser.parseLegacy("""{"code":0,"data":{"durl":[]}}""", 10).retryable)
        for (code in listOf(-101, -352, -412, 60004)) assertFalse(parse("""{"code":$code}"""))
        assertFalse(parse("""{"code":0,"data":{"encrypted":true}}"""))
        assertFalse(parse("""{"code":0,"data":{"live_status":0}}"""))
    }
}
