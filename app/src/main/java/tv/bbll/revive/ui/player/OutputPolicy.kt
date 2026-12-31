package tv.bbll.revive.ui.player

import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class DecoderProfile(val label: String) {
    STANDARD("通用"), TV("雷鸟 / TCL"), PROJECTOR("坚果");

    companion object {
        fun resolve(choice: Int, brand: String): DecoderProfile {
            if (choice in 1..3) return values()[choice - 1]
            val name = brand.lowercase()
            return when {
                listOf("jmgo", "j-mgo", "nut projector", "坚果").any { it in name } -> PROJECTOR
                listOf("雷鸟", "ffalcon", "if falcon", "tcl").any { it in name } -> TV
                else -> STANDARD
            }
        }
    }
}

internal object OutputPolicy {
    const val OFF = 0
    const val SEAMLESS = 1
    const val MATCH = 2

    fun frameRate(value: String?): Float? {
        val parts = value?.trim()?.split('/') ?: return null
        if (parts.size !in 1..2) return null
        val numerator = parts.first().toFloatOrNull() ?: return null
        val denominator = if (parts.size == 1) 1f else parts.last().toFloatOrNull() ?: return null
        if (denominator <= 0f) return null
        return (numerator / denominator).takeIf { it in 10f..240f }
    }

    data class Mode(val id: Int, val width: Int, val height: Int, val hz: Float)

    // A true multiple matters for fractional film rates (23.976 vs 24). Prefer
    // the current mode, then the highest compatible rate at the same resolution.
    fun match(fps: Float, current: Mode, supported: List<Mode>): Mode? {
        if (fps !in 10f..240f) return null
        fun fits(m: Mode): Boolean {
            if (m.width != current.width || m.height != current.height || m.hz !in 10f..480f) return false
            val factor = (m.hz / fps).roundToInt()
            return factor > 0 && abs(m.hz - factor * fps) < m.hz * 0.0005f
        }
        return current.takeIf(::fits) ?: supported.filter(::fits).maxByOrNull { it.hz }
    }

    // Positive means sound should be later. Advance the video clock, without
    // rewriting timestamps, altering the audio bitstream or shifting seek positions.
    fun videoClock(positionUs: Long, delayMs: Int, speed: Float): Long =
        positionUs + (delayMs.coerceIn(-500, 500) * 1000L * speed).toLong()

    fun delayLabel(ms: Int) = when {
        ms == 0 -> "同步"
        ms > 0 -> "声音延后 $ms ms"
        else -> "声音提前 ${-ms} ms"
    }
}
