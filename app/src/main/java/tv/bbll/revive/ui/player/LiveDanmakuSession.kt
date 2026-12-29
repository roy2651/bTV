package tv.bbll.revive.ui.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tv.bbll.revive.model.dm.DmModel

/** One room subscription. Callbacks run on the player's main dispatcher. */
internal class LiveDanmakuSession(
    private val nowMs: () -> Long,
    private val waitMs: suspend (Long) -> Unit = { delay(it) }
) {
    private var lastMessageMs: Long? = null

    fun needsHistory(): Boolean = lastMessageMs?.let { nowMs() - it >= 15_000L } ?: true

    suspend fun run(
        connect: suspend (onMessage: (DmModel) -> Unit, onDisconnected: () -> Unit) -> (() -> Unit),
        onMessage: (DmModel) -> Unit,
        pollHistory: suspend (initial: Boolean) -> Unit
    ) = coroutineScope {
        launch {
            var initial = true
            while (isActive) {
                if (needsHistory()) pollHistory(initial)
                initial = false
                waitMs(4_500L)
            }
        }
        var retryMs = 1_000L
        while (isActive) {
            val disconnected = CompletableDeferred<Unit>()
            try {
                val close = connect({ dm ->
                    if (isActive && !disconnected.isCompleted) {
                        lastMessageMs = nowMs()
                        retryMs = 1_000L
                        onMessage(dm)
                    }
                }, { disconnected.complete(Unit) })
                try {
                    disconnected.await()
                } finally {
                    close()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalArgumentException) {
                // An invalid chat host from room metadata must not terminate video playback.
            } finally {
                disconnected.complete(Unit)
                lastMessageMs = null
            }
            waitMs(retryMs)
            retryMs = (retryMs * 2L).coerceAtMost(30_000L)
        }
    }
}
