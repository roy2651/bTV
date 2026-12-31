package tv.bbll.revive.network

import org.junit.Assert.*
import org.junit.Test

class ShareTargetTest {
    @Test fun recognizesSharedUrlsAndDirectIds() {
        assertEquals(ShareTarget("bv", "BV1VDdmY6EXf"), ShareTarget.parse("bv1VDdmY6EXf"))
        assertEquals(ShareTarget("av", "1234"), ShareTarget.parse("AV1234"))
        assertEquals(ShareTarget("uid", "456"), ShareTarget.parse("UID：456"))
        assertEquals(ShareTarget("short", "dE34xy"), ShareTarget.parse("【一段分享】 https://b23.tv/dE34xy?track=123"))
        assertEquals(ShareTarget("ep", "56"), ShareTarget.parse("https://www.bilibili.com/bangumi/play/ep56?t=0"))
        assertEquals(ShareTarget("live", "123"), ShareTarget.parse("https://live.bilibili.com/123"))
        assertEquals(ShareTarget("uid", "123"), ShareTarget.parse("https://space.bilibili.com/123/video"))
        assertEquals(ShareTarget("bv", "BV1VDdmY6EXf"), ShareTarget.parse("https://m.bilibili.com/video/BV1VDdmY6EXf/"))
    }

    @Test fun untrustedHostsPortsAndUnsupportedPathsCannotResolve() {
        listOf("https://evil.example/video/BV1VDdmY6EXf", "https://b23.tv.example.com/path",
            "https://www.bilibili.com@evil.example/video/av1", "https://user@b23.tv/123",
            "https://b23.tv:8443/abc", "https://b23.tv/a%2fb", "https://live.bilibili.com/-2",
            "https://www.bilibili.com/video/uid123", "AV0", "12345", "BV音乐", "uid99999999999999999999999")
            .forEach { assertNull(it, ShareTarget.parse(it)) }
    }

    @Test fun subtitlesAreOrderedAndRestrictedToAssetDomains() {
        val tracks = subtitleTracks("""{"data":{"subtitle":{"subtitles":[
          {"lan":"en","subtitle_url":"//aisubtitle.hdslb.com/en.json"},
          {"lan":"zh","lan_doc":"简体中文","subtitle_url":"https://i0.hdslb.com/sub"},
          {"lan":"bad","subtitle_url":"https://evil.example/sub"}]}}}""")
        assertEquals(listOf("简体中文","en"), tracks.map { it.name })
        assertTrue(tracks[1].url.startsWith("https:"))
    }

    @Test fun seekSheetsHandleHeaderBoundariesAndMissingPages() {
        val data = SeekSheet.parse("""{"data":{"image":["//i0.hdslb.com/0","//i0.hdslb.com/1"],
            "img_x_len":2,"img_y_len":2,"index":[0,0,5,10,15,20,25]}}""")!!
        assertEquals(SeekSheet.Frame(0,0,0), data.frame(4900))
        assertEquals(SeekSheet.Frame(0,1,1), data.frame(15_000))
        assertEquals(SeekSheet.Frame(1,0,0), data.frame(20_000))
        assertNull(SeekSheet(listOf("one"),1,1,listOf(0,5)).frame(5000))
    }
}
