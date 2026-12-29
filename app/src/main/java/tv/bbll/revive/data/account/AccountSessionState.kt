package tv.bbll.revive.data.account

/** A pending restoration keeps no cookie snapshot. Removal takes effect even while the QR page is open. */
internal class AccountSessionState {
    var generation = 0L
        private set

    var pendingMid: Long? = null
        private set

    fun beginAdding(currentMid: Long) {
        generation++
        if (currentMid > 0L) pendingMid = currentMid
    }

    fun changed() {
        generation++
        pendingMid = null
    }

    fun removed(mid: Long) {
        if (pendingMid == mid) pendingMid = null
    }

    fun takePending(accounts: List<AccountManager.SavedAccount>): AccountManager.SavedAccount? {
        val mid = pendingMid ?: return null
        pendingMid = null
        return accounts.firstOrNull { it.mid == mid && it.cookies.isNotEmpty() }
    }

    fun beginSignOut(targetMid: Long, activeMid: Long): Boolean {
        if (targetMid <= 0L || targetMid != activeMid) return false
        changed()
        return true
    }
}
