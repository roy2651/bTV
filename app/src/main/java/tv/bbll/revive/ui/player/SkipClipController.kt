package tv.bbll.revive.ui.player

import com.google.gson.JsonElement
import tv.bbll.revive.fix.SkipSegment
import kotlin.math.roundToLong

/** Only explicit OP/ED markers are eligible. Time advances on visible, playing ticks. */
internal class SkipClipController {
    private var segments = emptyList<SkipSegment>()
    private val handled = mutableSetOf<String>()
    private val timer = VisibleCountdown(3_000)
    var active: SkipSegment? = null
        private set

    fun reset() {
        segments = emptyList()
        handled.clear()
        suspendPrompt()
    }

    fun bind(clips: List<SkipSegment?>?, episodeSkip: JsonElement?) {
        segments = markers(clips, episodeSkip)
        suspendPrompt()
    }

    fun suspendPrompt() {
        timer.reset()
        active = null
    }

    fun cancel(): Boolean {
        val segment = active ?: return false
        handled.add(keyFor(segment))
        suspendPrompt()
        return true
    }

    fun tick(positionMs: Long, durationMs: Long, now: Long): Int? {
        val segment = active
        if (segment == null && segments.isEmpty()) return null
        if (segment == null || !contains(segment, positionMs)) {
            suspendPrompt()
            val next = findEligibleSegment(segments, positionMs, durationMs) ?: return null
            if (keyFor(next) in handled) return null
            active = next
        }
        return timer.tick(now)
    }

    fun takeTarget(positionMs: Long, durationMs: Long): Long? {
        val segment = active ?: return null
        cancel()
        if (!contains(segment, positionMs) || durationMs <= 0L) return null
        return (segment.end * 1000).roundToLong().coerceAtMost(durationMs)
    }

    companion object {
        const val TYPE_OP = "CLIP_TYPE_OP"
        const val TYPE_ED = "CLIP_TYPE_ED"
        private const val MIN_REMAINING_MS = 3500L
        private const val DURATION_TOLERANCE_MS = 10_000L

        // The episode API can supply skip.op / skip.ed as pairs or named fields (seconds).
        fun markers(clips: List<SkipSegment?>?, episodeSkip: JsonElement?): List<SkipSegment> {
            val result = clips.orEmpty().filterNotNull().filter(::isSupported).toMutableList()
            if (episodeSkip?.isJsonObject == true) {
                for ((field, type) in listOf("op" to TYPE_OP, "ed" to TYPE_ED)) {
                    if (result.any { it.clipType == type }) continue
                    val data = episodeSkip.asJsonObject.get(field) ?: continue
                    fun value(key: String, index: Int): Double? {
                        val v = when {
                            data.isJsonObject -> data.asJsonObject.get(key)
                            data.isJsonArray && data.asJsonArray.size() == 2 -> data.asJsonArray[index]
                            else -> null
                        } ?: return null
                        return if (v.isJsonPrimitive) v.asString.toDoubleOrNull() else null
                    }
                    val segment = SkipSegment(type, value("start", 0) ?: continue, value("end", 1) ?: continue)
                    if (isSupported(segment)) result.add(segment)
                }
            }
            return result.distinctBy(::keyFor)
        }

        fun isSupported(segment: SkipSegment?): Boolean =
            segment != null && segment.start.isFinite() && segment.end.isFinite() &&
                segment.start >= 0 && segment.end > segment.start &&
                (segment.clipType == TYPE_OP || segment.clipType == TYPE_ED)

        fun contains(segment: SkipSegment?, positionMs: Long): Boolean {
            if (segment == null || !isSupported(segment) || positionMs < 0L) return false
            return positionMs in (segment.start * 1000).roundToLong() until (segment.end * 1000).roundToLong()
        }

        fun findEligibleSegment(segments: List<SkipSegment?>?, positionMs: Long, durationMs: Long) =
            segments.orEmpty().firstOrNull {
                if (it == null || !contains(it, positionMs)) return@firstOrNull false
                val end = (it.end * 1000).roundToLong()
                (durationMs <= 0L ||
                    (end <= durationMs + DURATION_TOLERANCE_MS && !(it.start == 0.0 && end >= durationMs))) &&
                    end - positionMs >= MIN_REMAINING_MS
            }

        private fun keyFor(segment: SkipSegment) = "${segment.clipType}:${segment.start}:${segment.end}"
    }
}
