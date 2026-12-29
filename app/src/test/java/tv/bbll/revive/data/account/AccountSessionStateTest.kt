package tv.bbll.revive.data.account

import org.junit.Assert.*
import org.junit.Test

class AccountSessionStateTest {
    private val first = AccountManager.SavedAccount(1, "A", "", 0, "", mapOf("test" to "one"))
    private val second = first.copy(mid = 2, nickname = "B", cookies = mapOf("test" to "two"))

    @Test fun cancelRestoresLatestSnapshotOnceEvenAfterRefreshingQr() {
        val state = AccountSessionState()
        state.beginAdding(first.mid)
        state.beginAdding(0)
        val updated = first.copy(cookies = mapOf("test" to "updated"))
        assertEquals(updated, state.takePending(listOf(second, updated)))
        assertNull(state.takePending(listOf(first)))
    }

    @Test fun removeWhileAddingInvalidatesPendingAccount() {
        val state = AccountSessionState()
        state.beginAdding(first.mid)
        state.removed(first.mid)
        assertNull(state.pendingMid)
        assertNull(state.takePending(listOf(first)))
    }

    @Test fun removalOutsideDialogCannotRestoreFromAnOldCopy() {
        val state = AccountSessionState()
        state.beginAdding(first.mid)
        assertNull(state.takePending(listOf(second)))
        assertNull(state.pendingMid)
    }

    @Test fun staleSignOutDoesNotInvalidateTheNewSession() {
        val state = AccountSessionState()
        state.changed()
        val version = state.generation
        assertFalse(state.beginSignOut(first.mid, second.mid))
        assertFalse(state.beginSignOut(0, 0))
        assertEquals(version, state.generation)
        assertTrue(state.beginSignOut(second.mid, second.mid))
        assertNotEquals(version, state.generation)
    }
}
