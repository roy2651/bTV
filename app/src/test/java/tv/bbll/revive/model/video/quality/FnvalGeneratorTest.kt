package tv.bbll.revive.model.video.quality

import org.junit.Assert.assertEquals
import org.junit.Test

class FnvalGeneratorTest {

    @Test
    fun highBitrateQualitiesEnableFullDashFlags() {
        assertEquals(4048, FnvalGenerator.getFnval(VideoQuality.Q4K))
        assertEquals(4048, FnvalGenerator.getFnval(VideoQuality.HDR))
        assertEquals(4048, FnvalGenerator.getFnval(VideoQuality.Dolby))
        assertEquals(4048, FnvalGenerator.getFnval(VideoQuality.Q8K))
        assertEquals(16, FnvalGenerator.getFnval(VideoQuality.Q1080P))
        assertEquals(16, FnvalGenerator.getFnval(VideoQuality.Q720P))
    }

    @Test
    fun getFourkMatches120Threshold() {
        assertEquals(1, FnvalGenerator.getFourk(VideoQuality.Q4K))
        assertEquals(1, FnvalGenerator.getFourk(VideoQuality.Q8K))
        assertEquals(0, FnvalGenerator.getFourk(VideoQuality.Q1080P60))
        assertEquals(0, FnvalGenerator.getFourk(VideoQuality.Q1080P))
    }
}
