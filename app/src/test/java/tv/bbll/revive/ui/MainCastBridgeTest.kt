package tv.bbll.revive.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.cast.CastPlayRequest

class MainCastBridgeTest {
    private var ready = false
    private val opened = mutableListOf<String>()
    private var playerLookups = 0
    private val bridge = MainCastBridge(
        canNavigate = { ready },
        notifyPlay = {},
        currentPlayerFragment = { playerLookups++; null },
        popPlayerImmediate = { error("No player open") },
        popPlayer = { error("No player open") },
        postDelayed = { _, _ -> },
        openLivePlayer = { room, _ -> opened.add("live:$room") },
        openPgcPlayer = { ep, _, _, _, _, _ -> opened.add("ep:$ep") },
        openVideoPlayer = { bvid, _, _, _, _ -> opened.add(bvid) }
    )

    @Test fun resumeOnlyOpensTheLatestPendingRequestOnce() {
        bridge.onCastPlay(CastPlayRequest(bvid = "BV1"))
        bridge.onCastPlay(CastPlayRequest(roomId = 42))
        bridge.onHostResumed() // e.g. FragmentManager still has saved state
        assertEquals(0, playerLookups)
        assertTrue(opened.isEmpty())
        ready = true
        bridge.onHostResumed()
        bridge.onHostResumed()
        assertEquals(listOf("live:42"), opened)
    }

    @Test fun stopCancelsDeferredPlayAndForegroundPlayIsImmediate() {
        bridge.onCastPlay(CastPlayRequest(roomId = 42))
        bridge.onCastStop()
        assertEquals(0, playerLookups)
        ready = true
        bridge.onHostResumed()
        assertTrue(opened.isEmpty())
        bridge.onCastPlay(CastPlayRequest(epId = 7))
        assertEquals(listOf("ep:7"), opened)
    }
}
