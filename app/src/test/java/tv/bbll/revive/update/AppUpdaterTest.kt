package tv.bbll.revive.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test
    fun releasePageUsesOurRepositoryAndTheExactSignedAsset() {
        val json = """{"tag_name":"v2.0.1","assets":[{"name":"bTV-v2.0.1.apk"}],"body":"更新"}"""
        val release = AppUpdater.parseRelease(json)
        assertTrue(release.page == "https://github.com/roy2651/bTV/releases/tag/v2.0.1")
        assertTrue(AppUpdater.isRemoteVersionNewer(release.tag, "2.0.0"))
        assertTrue(runCatching { AppUpdater.parseRelease(json.replace("bTV-", "debug-")) }.isFailure)
        assertTrue(runCatching { AppUpdater.parseRelease(json.replace("v2.", "../v2.")) }.isFailure)
        assertTrue(runCatching { AppUpdater.parseRelease(json.replaceFirst("{", """{"draft":true,""")) }.isFailure)
    }


    @Test
    fun isRemoteVersionNewer_comparesSemanticSegments() {
        assertTrue(AppUpdater.isRemoteVersionNewer("rv2.1.0", "rv2.0.0"))
        assertTrue(AppUpdater.isRemoteVersionNewer("rv2.0.1", "rv2.0.0"))
        assertFalse(AppUpdater.isRemoteVersionNewer("rv2.0.0", "rv2.0.0"))
        assertFalse(AppUpdater.isRemoteVersionNewer("rv1.7.0", "rv2.0.0"))
    }

    @Test
    fun shouldPromptUpdate_respectsIgnoredTagOnSilentCheckOnly() {
        assertFalse(AppUpdater.shouldPromptUpdate("rv3.0.2", "rv3.0.1", silent = true, ignoredTag = "rv3.0.2"))
        assertFalse(AppUpdater.shouldPromptUpdate("rv3.0.2", "rv3.0.1", silent = true, ignoredTag = " RV3.0.2 "))
        assertTrue(AppUpdater.shouldPromptUpdate("rv3.1.0", "rv3.0.1", silent = true, ignoredTag = "rv3.0.2"))
        assertTrue(AppUpdater.shouldPromptUpdate("rv3.0.2", "rv3.0.1", silent = false, ignoredTag = "rv3.0.2"))
        assertFalse(AppUpdater.shouldPromptUpdate("rv3.0.1", "rv3.0.1", silent = false, ignoredTag = ""))
    }
}
