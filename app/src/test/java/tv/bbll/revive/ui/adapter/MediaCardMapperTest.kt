package tv.bbll.revive.ui.adapter

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import tv.bbll.revive.model.favorite.FavoriteMediaModel
import tv.bbll.revive.model.lane.LaneItemModel
import tv.bbll.revive.model.live.LiveRoomItem
import tv.bbll.revive.model.search.SearchItemModel
import tv.bbll.revive.model.search.SearchType
import tv.bbll.revive.model.series.SeriesModel
import tv.bbll.revive.model.video.HistoryVideoModel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.response.FavoriteFolderDetailWrapper

class MediaCardMapperTest {
    private val gson = Gson()
    private val mapper = MediaCardMapper

    private fun lane(json: String) = mapper.fromLaneItem(gson.fromJson(json, LaneItemModel::class.java))

    @Test fun cinemaRecommendationResolvesSeasonInsteadOfPlayingUnrelatedEpisodeWithSameNumber() {
        val card = lane("""{"title":"奥德赛","season_id":261280,"episode_id":261280,
            "link":"https://www.bilibili.com/bangumi/play/ss261280?theme=movie",
            "link_type":3,"link_value":261280,"new_ep":{"id":9632181}}""")
        assertEquals(261280L, card.seasonId)
        assertEquals(0L, card.epId)
        assertEquals(0L, lane("""{"season_id":12,"episode_id":12}""").epId)
        assertEquals(0L, lane("""{"season_id":12,"episode_id":12,"link_type":6}""").epId)
        assertEquals(34L, lane("""{"season_id":12,"episode_id":34,"link_type":6}""").epId)
        assertEquals(0L, lane("""{"season_id":12,"episode_id":34,"link_type":3}""").epId)
        assertEquals(12L, lane("""{"link_type":3,"link_value":12}""").seasonId)
    }

    @Test fun explicitEpisodeLinkTakesPrecedenceAndPreservesSeason() {
        val card = lane("""{"season_id":28747,"episode_id":28747,
            "link":"https://www.bilibili.com/bangumi/play/ep733316#comments"}""")
        assertEquals(28747L, card.seasonId)
        assertEquals(733316L, card.epId)
        assertEquals(10L, lane("""{"link_type":6,"link_value":10,"season_id":10}""").epId)
    }

    @Test fun searchAndHomeKeepSeasonAndFollowingKeepsEpisode() {
        val search = gson.fromJson("""{"pgc_season_id":333,"media_id":444,"id":555}""", SearchItemModel::class.java)
        val lane = gson.fromJson("""{"season_id":333,"oid":555,"episode_id":101}""", LaneItemModel::class.java)
        val followed = gson.fromJson("""{"first_ep":101,"season_id":333}""", SeriesModel::class.java)
        val cards = listOf(
            mapper.fromSearchItem(search, SearchType.Animation, "番剧"),
            mapper.fromSearchItem(search, SearchType.FilmAndTv, "电影"),
            mapper.fromLaneItem(lane),
            mapper.fromFollowingSeries(followed)
        )
        for (card in cards) {
            assertEquals(MediaKind.PGC, card.kind)
            assertEquals(333L, card.seasonId)
            assertEquals(0L, card.aid)
            assertEquals("", card.bvid)
        }
        assertEquals(0L, cards.first().epId)
        assertEquals(101L, cards[2].epId)
        assertEquals(101L, cards.last().epId)
        assertEquals(FeedEntryId.Following(333L), cards.last().feedId)
    }

    @Test fun searchMapsEpisodeAndNeverTurnsMediaIdIntoAnArchive() {
        val episode = gson.fromJson("""{"season_id":42,"ep_id":12}""", SearchItemModel::class.java)
        val card = mapper.fromSearchItem(episode, SearchType.FilmAndTv, "电影")
        assertEquals(12L, card.epId)
        assertEquals(42L, card.seasonId)
        val missing = gson.fromJson("""{"media_id":111,"id":99}""", SearchItemModel::class.java)
        val invalid = mapper.fromSearchItem(missing, SearchType.Animation, "番剧")
        assertEquals(MediaKind.PGC, invalid.kind)
        assertEquals(0L, invalid.aid)
        assertEquals(0L, invalid.seasonId)
        assertEquals(0L, invalid.epId)
    }

    @Test fun userAndVideoSearchCardsCarryTheirOwnTypeAndIdentifiers() {
        val item = gson.fromJson("""{"id":90,"mid":"123","bvid":"BVtest"}""", SearchItemModel::class.java)
        val user = mapper.fromSearchItem(item, SearchType.User, "用户")
        val video = mapper.fromSearchItem(item, SearchType.Video, "视频")
        assertEquals(MediaKind.USER, user.kind)
        assertEquals("123", user.upMid)
        assertEquals("", user.bvid)
        assertEquals(MediaKind.VIDEO, video.kind)
        assertEquals("BVtest", video.bvid)
        assertEquals(90L, video.aid)
    }

    private fun history(json: String) = mapper.fromHistory(gson.fromJson(json, HistoryVideoModel::class.java))

    @Test fun liveRoomKeepsBroadcasterSeparateFromVideoId() {
        val room = gson.fromJson("""{"roomid":98765,"uid":123}""", LiveRoomItem::class.java)
        val live = mapper.fromLiveRoom(room)
        assertTrue(live.isLive)
        assertEquals(98765L, live.roomId)
        assertEquals("123", live.upMid)
        assertEquals("", live.bvid)
    }

    @Test fun liveAndArchiveWithSameNumberStayDistinctForPlaybackAndRemoval() {
        val live = history("""{"history":{"business":"live","oid":98765},"progress":31}""")
        val video = history("""{"history":{"business":"archive","oid":98765,"cid":99},"progress":31}""")
        assertTrue(live.isLive)
        assertEquals(98765L, live.roomId)
        assertEquals(0L, live.aid)
        assertEquals(0L, live.resumeSec)
        assertEquals(FeedEntryId.History("live_98765"), live.feedId)
        assertEquals(MediaKind.VIDEO, video.kind)
        assertEquals(98765L, video.aid)
        assertEquals(99L, video.cid)
        assertEquals(31L, video.resumeSec)
        assertEquals(FeedEntryId.History("archive_98765"), video.feedId)
        assertEquals(2, setOf(live.feedId, video.feedId).size)
        val items = mutableListOf(live, video)
        assertEquals(0, items.removeById(live.feedId!!))
        assertEquals(listOf(video), items)
    }

    @Test fun pgcHistoryResumesEpisodeAndUnknownTypesCannotDeleteAnArchive() {
        val pgc = history("""{"history":{"business":"pgc","oid":14,"epid":28},"kid":75,"progress":31}""")
        assertEquals(MediaKind.PGC, pgc.kind)
        assertEquals(28L, pgc.epId)
        assertEquals(31L, pgc.resumeSec)
        assertEquals(0L, pgc.aid)
        assertEquals(FeedEntryId.History("pgc_75"), pgc.feedId)
        val unknown = history("""{"history":{"business":"article","oid":14}}""")
        assertEquals(MediaKind.UNSUPPORTED, unknown.kind)
        assertEquals(0L, unknown.aid)
        assertNull(unknown.feedId)
        assertNull(history("""{"history":{"business":"live","oid":0}}""").feedId)
    }

    @Test fun favoriteRemovalUsesFolderAndTopLevelResourceIdAndType() {
        val response = gson.fromJson(
            """{"medias":[{"id":12345,"type":2,"bvid":"BVexample","history":{"oid":301},"upper":{"name":"UP"}}]}""",
            FavoriteFolderDetailWrapper::class.java
        )
        val item = mapper.fromFavorite(response.medias.single(), 77L)
        assertEquals("UP", item.upName)
        assertEquals(12345L, item.aid)
        val id = item.feedId as FeedEntryId.Favorite
        assertEquals(
            mapOf("resources" to "12345:2", "media_id" to "77"),
            BiliExtApi.favoriteDeleteFields(id.resourceId, id.type, id.folderId)
        )
        assertEquals("12345:12", BiliExtApi.favoriteDeleteFields(12345L, 12, 77L)?.get("resources"))
    }

    @Test fun incompleteFavoritesCannotIssueRemoval() {
        val item = gson.fromJson("""{"type":2,"bvid":"BVexample"}""", FavoriteMediaModel::class.java)
        assertNull(mapper.fromFavorite(item, 77L).feedId)
        assertNull(BiliExtApi.favoriteDeleteFields(0L, 2, 77L))
        assertNull(BiliExtApi.favoriteDeleteFields(12L, 0, 77L))
        assertNull(BiliExtApi.favoriteDeleteFields(12L, 2, 0L))
    }
}
