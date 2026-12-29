package tv.bbll.revive.util

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.model.video.VideoModel

class VideoStaffHelperTest {

    @Test
    fun resolveStaff_deserializesAndDeduplicatesCollabStaff() {
        val json = """
            {
              "bvid": "BV1xx411c7mD",
              "title": "合作视频",
              "owner": { "mid": "1001", "name": "主UP", "face": "https://a.jpg" },
              "staff": [
                { "mid": 1001, "title": "UP主", "name": "主UP", "face": "https://a.jpg", "follower": 1000 },
                { "mid": 1002, "title": "剪辑", "name": "合作UP", "face": "https://b.jpg", "follower": 500 },
                { "mid": 1002, "title": "重复", "name": "合作UP", "face": "https://b.jpg" },
                { "mid": 0, "title": "无效", "name": "无效" }
              ]
            }
        """.trimIndent()
        val video = Gson().fromJson(json, VideoModel::class.java)
        val staff = VideoStaffHelper.resolveStaff(video)
        assertEquals(2, staff.size)
        assertEquals("1001", staff[0].mid)
        assertEquals("主UP · UP主", staff[0].chipLabel())
        assertEquals("主UP  (UP主)", staff[0].pickerLabel())
        assertEquals("1002", staff[1].mid)
        assertEquals("合作UP · 剪辑", staff[1].chipLabel())
        assertEquals("主UP  (UP主) · 合作UP  (剪辑)", VideoStaffHelper.formatSummary(staff))
    }

    @Test
    fun resolveStaff_fallsBackToOwnerWhenNoStaffPresent() {
        val json = """
            {
              "bvid": "BV1xx411c7mE",
              "owner": { "mid": "2001", "name": "单人UP", "face": "https://c.jpg" }
            }
        """.trimIndent()
        val video = Gson().fromJson(json, VideoModel::class.java)
        val staff = VideoStaffHelper.resolveStaff(video)
        assertEquals(1, staff.size)
        assertEquals("2001", staff[0].mid)
        assertEquals("单人UP", staff[0].chipLabel())
        assertEquals("单人UP", staff[0].pickerLabel())
        assertTrue(VideoStaffHelper.resolveStaff(null).isEmpty())
    }
}
