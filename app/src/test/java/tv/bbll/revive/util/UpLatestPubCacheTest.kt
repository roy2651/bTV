package tv.bbll.revive.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class UpLatestPubCacheTest {

    @Test
    fun putFlushAndReload_persistsTimestampsAndRespectsTtl() {
        val dir = createTempDirectory("up-pub-cache-test").toFile()
        try {
            val file = File(dir, UpLatestPubCache.CACHE_FILE_NAME)
            val cache = UpLatestPubCache(file, ttlMs = 10_000L)
            cache.put("1001", 1_794_182_400L, nowMs = 1_000L)
            cache.put("1002", 0L, nowMs = 1_000L)
            cache.putIfNewer("1001", 1_700_000_000L, nowMs = 2_000L) // older, should not overwrite
            cache.flush()

            val reloaded = UpLatestPubCache(file, ttlMs = 10_000L)
            assertEquals(1_794_182_400L, reloaded.getTimestamp("1001"))
            assertEquals(0L, reloaded.getTimestamp("1002"))
            assertNull(reloaded.getTimestamp("9999"))
            assertTrue(reloaded.isFresh("1001", nowMs = 5_000L))
            assertFalse(reloaded.isFresh("1001", nowMs = 20_000L))

            reloaded.putIfNewer("1001", 1_800_000_000L, nowMs = 20_000L)
            assertEquals(1_800_000_000L, reloaded.getTimestamp("1001"))
            assertTrue(reloaded.isFresh("1001", nowMs = 25_000L))
        } finally {
            dir.deleteRecursively()
        }
    }
}
