package tv.bbll.revive.ui.player

/** The UI polls every 250 ms. Do not charge the viewer for a stalled or hidden UI. */
internal class VisibleCountdown(private val durationMs: Long) {
    private var remaining = durationMs
    private var last: Long? = null
    fun pause() { last = null }
    fun reset() {
        remaining = durationMs
        pause()
    }
    fun tick(now: Long): Int {
        last?.let { remaining = (remaining - (now - it).coerceIn(0, 500)).coerceAtLeast(0) }
        last = now
        return ((remaining + 999) / 1000).toInt()
    }
}

internal class NextUp {
    class Plan(val title: String, val play: () -> Unit)
    private val timer = VisibleCountdown(5_000)
    var plan: Plan? = null
        private set
    var cancelled = false
        private set

    fun reset() {
        cancelled = false
        clearPlan()
    }
    fun clearPlan() {
        timer.reset()
        plan = null
    }
    fun cancel() {
        cancelled = true
        clearPlan()
    }

    fun pause() = timer.pause()
    fun prepare(resolve: () -> Plan?): Boolean {
        if (cancelled) return false
        if (plan == null) plan = resolve()
        return plan != null
    }

    /** If a seek or ED skip reaches the end early, finish the visible countdown at EOF. */
    fun tick(now: Long, remainingMs: Long, speed: Float, ended: Boolean,
             resolve: () -> Plan?): Int? {
        if (cancelled) return null
        if (!ended && remainingMs > 5_000 * speed) {
            if (plan != null) clearPlan()
            return null
        }
        if (!prepare(resolve)) return null
        val target = plan ?: return null
        val seconds = timer.tick(now)
        if (ended && seconds == 0) {
            cancel()
            target.play()
            return null
        }
        return seconds.coerceAtLeast(1)
    }
}

/** A held direction must never also commit a seek on release. */
internal class RightPress {
    private var down = false
    var boosted = false
        private set
    val pressed get() = down
    fun start(): Boolean {
        if (down) return false
        down = true
        return true
    }
    fun hold(): Boolean {
        if (!down || boosted) return false
        boosted = true
        return true
    }
    fun finish(cancelled: Boolean): Boolean {
        val seek = down && !cancelled && !boosted
        down = false
        boosted = false
        return seek
    }
}

internal data class BufferPlan(
    val minMs: Int, val maxMs: Int, val startMs: Int, val resumeMs: Int, val targetMiB: Int
) {
    companion object {
        fun forDevice(live: Boolean, lowRam: Boolean) = when {
            live -> BufferPlan(4_000, 12_000, 1_000, 2_000, if (lowRam) 16 else 32)
            lowRam -> BufferPlan(10_000, 22_000, 1_500, 3_500, 24)
            else -> BufferPlan(16_000, 35_000, 1_200, 3_000, 64)
        }
    }
}
