package tv.bbll.revive.network

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import tv.bbll.revive.network.response.LiveCategoryDetailListWrapper

class FollowingLiveTest {
    private fun followed(data: String, page: Int = 1) =
        FollowingLive.parse("""{"code":0,"data":{$data}}""", page)

    @Test fun onlyLiveRoomsWithRealIdsAndMetadataAreReturned() {
        val page = followed("""
            "rooms":[
              {"roomid":7,"uid":99,"uname":"主播","live_status":1,"title":"开播","area_name":"音乐","online":1000,"keyframe":"poster"},
              {"roomid":7,"live_status":1},{"roomid":11,"live_status":0},
              {"roomid":12,"live_status":2},{"roomid":0,"live_status":1},{"roomid":14}
            ],"total_page":1
        """)
        assertFalse(page.hasMore)
        val room = page.rooms.single()
        assertEquals(7L, room.roomid)
        assertEquals("99", room.uid)
        assertEquals("主播", room.uname)
        assertEquals("开播", room.title)
        assertEquals("音乐", room.area_v2_name)
        assertEquals("poster", room.cover)
        assertEquals(1000L, room.online)
    }

    @Test fun followPagesCanSkipOfflinePeopleAndKeepTheCorrectServerCursor() {
        val first = followed(""""rooms":[{"roomid":11,"live_status":0}],"count":25""")
        assertTrue(first.rooms.isEmpty())
        assertTrue(first.hasMore)
        val second = followed(""""list":[{"room_id":12,"live_status":"1"}],"count":25""", page = 2)
        assertFalse(second.hasMore)
        assertEquals(12L, second.rooms.single().roomid)
    }

    @Test fun stopAfterAllLiveRoomsEvenWhenThereAreMoreOfflineAccounts() {
        val none = followed(""""rooms":[{"roomid":5,"live_status":0}],"live_count":0,"count":300""")
        assertFalse(none.hasMoreLiveRooms(emptySet()))
        val page = followed(""""rooms":[{"roomid":9,"live_status":1}],"live_count":2,"total_page":20""")
        assertTrue(page.hasMoreLiveRooms(emptySet()))
        assertTrue(page.hasMoreLiveRooms(setOf(9L)))
        assertFalse(page.hasMoreLiveRooms(setOf(3L)))
    }

    @Test fun expiredLoginAndInvalidResponsesAreNotEmptyFollowLists() {
        assertTrue(FollowingLive.parse("""{"code":-101}""", 1).needsLogin)
        assertNotNull(FollowingLive.parse("""{"code":-412}""", 1).error)
        assertNotNull(followed(""""unexpected":1""").error)
        assertTrue(followed(""""rooms":[],"count":0""").rooms.isEmpty())
        assertNull(followed(""""rooms":[],"count":0""").error)
    }

    private fun category(fields: String, size: Int) = Gson().fromJson(
        """{$fields,"list":[${List(size) { "{}" }.joinToString()}]}""", LiveCategoryDetailListWrapper::class.java
    )

    @Test fun categoryUsesCountWhenHasMoreIsMissing() {
        val page = category(""""count":41""", 20)
        assertTrue(page.hasNextPage(1))
        assertTrue(page.hasNextPage(2))
        assertFalse(page.hasNextPage(3))
        assertFalse(category(""""count":500""", 0).hasNextPage(1))
    }

    @Test fun categoryRespectsExplicitServerEndAndFallsBackToFullPage() {
        assertFalse(category(""""has_more":0,"count":500""", 20).hasNextPage(1))
        assertTrue(category(""""has_more":1""", 3).hasNextPage(1))
        assertTrue(category(""""tags":[]""", 20).hasNextPage(1))
        assertFalse(category(""""tags":[]""", 4).hasNextPage(1))
    }

    @Test fun missingLiveCountDoesNotScanAllOfflinePagesAtOnce() {
        val offline = followed(""""rooms":[{"roomid":5,"live_status":0}],"count":4000""")
        assertTrue(offline.hasMoreLiveRooms(emptySet()))
        assertTrue(FollowingLive.canAutoAdvance(1, 1))
        assertTrue(FollowingLive.canAutoAdvance(1, 2))
        assertFalse(FollowingLive.canAutoAdvance(1, 3))
        assertTrue(FollowingLive.canAutoAdvance(4, 4))
        assertFalse(FollowingLive.canAutoAdvance(4, 6))
    }

    @Test fun respectServerPageSizeAndNullablePagingFlags() {
        val data = """"rooms":[{"roomid":10,"live_status":1}],"has_more":null,"pageSize":10,"count":15"""
        assertTrue(followed(data).hasMore)
        assertFalse(followed(data, page = 2).hasMore)
        assertFalse(followed("""$data,"liveCount":1""").hasMoreLiveRooms(emptySet()))
        assertTrue(category(""""has_more":true""", 1).hasNextPage(1))
        assertFalse(category(""""has_more":false,"count":100""", 20).hasNextPage(1))
        assertTrue(category(""""has_more":null,"page_size":10,"count":15""", 10).hasNextPage(1))
    }
}
