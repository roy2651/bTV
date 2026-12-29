package tv.bbll.revive.ui.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.model.dm.DmModel

class LiveDanmakuSessionTest {
    @Test
    fun fallbackReturnsAfterSilenceOrCloseAndRetriesStopOnCancellation() = runBlocking {
        withTimeout(3_000L) {
            var now = 0L
            val sleeps = Channel<Pair<Long, CompletableDeferred<Unit>>>(Channel.UNLIMITED)
            val session = LiveDanmakuSession({ now }) { duration ->
                val wake = CompletableDeferred<Unit>()
                sleeps.send(duration to wake)
                wake.await()
            }
            val messages = mutableListOf<String>()
            val listeners = mutableListOf<(DmModel) -> Unit>()
            val disconnects = mutableListOf<() -> Unit>()
            var released = 0
            var polls = 0
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                session.run(
                    connect = { receive, disconnect ->
                        listeners.add(receive)
                        disconnects.add(disconnect)
                        val release: () -> Unit = { released++ }
                        release
                    },
                    onMessage = { messages.add(it.content) },
                    pollHistory = { polls++ }
                )
            }
            val pollTimer = sleeps.receive()
            assertEquals(4_500L, pollTimer.first)
            assertEquals(1, polls)
            listeners[0](DmModel().apply { content = "first" })
            assertFalse(session.needsHistory())
            now = 15_001L
            assertTrue(session.needsHistory())
            listeners[0](DmModel().apply { content = "second" })
            disconnects[0]()
            val retry = sleeps.receive()
            assertEquals(1_000L, retry.first)
            assertTrue(session.needsHistory())
            assertEquals(1, released)
            pollTimer.second.complete(Unit)
            assertEquals(4_500L, sleeps.receive().first)
            assertEquals(2, polls)

            retry.second.complete(Unit)
            kotlinx.coroutines.yield()
            listeners[0](DmModel().apply { content = "obsolete" })
            disconnects[1]()
            val next = sleeps.receive()
            assertEquals(2_000L, next.first)
            next.second.complete(Unit)
            kotlinx.coroutines.yield()
            listeners[2](DmModel().apply { content = "reconnected" })
            job.cancelAndJoin()
            listeners[2](DmModel().apply { content = "late" })
            disconnects[2]()
            assertEquals(3, released)
            assertEquals(listOf("first", "second", "reconnected"), messages)
            assertTrue(sleeps.tryReceive().isFailure)
        }
    }
}
