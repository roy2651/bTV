package tv.bbll.revive.ui.player

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test
import tv.bbll.revive.model.player.PlayInfoModel

class VodQualityMenuTest {
    private fun info(json: String) = Gson().fromJson(json, PlayInfoModel::class.java)

    @Test fun onlyMarkPreviewWhenSpecifiedByThePlaybackResponse() {
        assertTrue(info("""{"is_preview":1}""").isPreview)
        assertTrue(info("""{"is_preview":true}""").isPreview)
        assertFalse(info("""{"is_preview":0}""").isPreview)
        assertFalse(info("""{"support_formats":[{"need_vip":true}]}""").isPreview)
    }

    @Test fun guestSeesOnlyAdvertisedAndDeliveredTiersAndCheckmarkFollowsTheActualStream() {
        val data = info("""{
            "quality":64, "accept_quality":[112,80,64,32,16],
            "accept_description":["高清","1080P 高清","720P 准高清","480P 标清","360P 流畅"],
            "support_formats":[{"quality":112,"new_description":"1080P 高码率"}],
            "dash":{"video":[{"id":32,"baseUrl":"a"},{"id":32,"base_url":"b"},
                {"id":16,"base_url":null,"backup_url":["c"]},{"id":64,"base_url":""}]}
        }""")
        val selected = StreamSelector.select(data, SourceChoice(), "AVC", capableTv)!!
        val rows = VodQualityMenu.rows(data, selected.quality, loggedIn = false, vip = false)
        assertEquals(listOf(112, 80, 64, 32, 16), rows.map { it.quality })
        assertEquals("1080P 高码率", rows.first().title)
        assertEquals("通常需大会员", rows.first().hint)
        assertEquals("登录后确认", rows[1].hint)
        assertEquals(32, rows.single { it.current }.quality)
        assertEquals(listOf(32, 16), rows.filter { it.selectable }.map { it.quality })
    }

    @Test fun flagsDoNotOverrideDeliveredStreamsOrGrantUnauthorizedStreams() {
        val data = info("""{"support_formats":[
            {"quality":127,"need_vip":true},{"quality":120,"need_vip":1},
            {"quality":116,"need_vip":false},{"quality":80,"need_login":"1"}],
            "dash":{"video":[{"id":120,"base_url":"video"},{"id":32,"base_url":"sd"}]}}""")
        val guest = VodQualityMenu.rows(data, 32, loggedIn = false, vip = false)
        assertEquals("需大会员", guest[0].hint)
        assertEquals("大会员", guest[1].hint)
        assertTrue(guest[1].selectable)
        assertFalse(guest[2].hint.contains("会员"))
        assertEquals("需登录", guest[3].hint)
        val member = VodQualityMenu.rows(data, 120, loggedIn = true, vip = true)
        assertEquals("暂不可用", member[0].hint)
        assertFalse(member[0].selectable)
        assertTrue(member[1].current)
    }

    @Test fun durlMayRequestOtherAdvertisedTiersButRespectsExplicitRequirements() {
        val data = info("""{"quality":16,"durl":[{"url":"video"}],"accept_quality":[32,16],
            "support_formats":[{"quality":80,"need_login":true},{"quality":112,"need_vip":"true"}]}""")
        val guest = VodQualityMenu.rows(data, 16, loggedIn = false, vip = false)
        assertEquals(listOf(32, 16), guest.filter { it.selectable }.map { it.quality })
        assertEquals("360P", guest.last().title)
        assertTrue(VodQualityMenu.rows(data, 16, loggedIn = true, vip = true).all { it.selectable })
    }

    @Test fun restoredAccountCanVerifyPremiumDurlWhileTheProfileIsLoading() {
        val data = info("""{"durl":[{"url":"video"}],"support_formats":[{"quality":120,"need_vip":true}]}""")
        val pending = VodQualityMenu.rows(data, 32, loggedIn = true, vip = null).first()
        assertTrue(pending.selectable)
        assertFalse(pending.current)
        assertEquals("按确定验证会员", pending.hint)
        assertFalse(VodQualityMenu.rows(data, 32, loggedIn = false, vip = null).first().selectable)
        assertFalse(VodQualityMenu.rows(data, 32, loggedIn = true, vip = false).first().selectable)
    }

    @Test fun deviceRestrictionsOnlyOverrideAvailableQualities() {
        val data = info("""{"support_formats":[{"quality":126,"need_vip":true}],
            "dash":{"video":[{"id":120,"base_url":"video"},{"id":80,"base_url":"hd"}]}}""")
        val rows = VodQualityMenu.rows(data, 80, false, false, unsupported = setOf(126, 120))
        assertEquals("需大会员", rows.first().hint)
        assertEquals("设备不支持", rows[1].hint)
        assertEquals(listOf(80), rows.filter { it.selectable }.map { it.quality })
    }

    @Test fun missingMetadataDoesNotInventChoices() {
        val special = info("""{"support_formats":[{"quality":100,"display_desc":"智能修复"}]}""")
        assertEquals("智能修复", VodQualityMenu.shortLabel(special, 100))
        assertEquals("画质", VodQualityMenu.shortLabel(null, 99))
        assertEquals("1080P60", VodQualityMenu.shortLabel(null, 116))
        assertTrue(VodQualityMenu.rows(info("{}"), 0, false, false).isEmpty())
        val data = info("""{"dash":{"video":[{"id":74,"base_url":"only"}]}}""")
        assertEquals("720P60", VodQualityMenu.rows(data, 74, false, false).single().title)
    }
}
