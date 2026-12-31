package tv.bbll.revive.ui.player

import android.view.View
import android.widget.TextView
import androidx.media3.common.Player
import com.google.gson.JsonElement
import tv.bbll.revive.R
import tv.bbll.revive.fix.SkipSegment

/** A single non-focusable panel keeps OP/ED and next-up controls mutually exclusive. */
internal class PlaybackPromptController(
    root: View,
    private val seek: (Long) -> Unit,
    private val resolveNext: () -> NextUp.Plan?
) {
    private val panel = root.findViewById<View>(R.id.view_next)
    private val seconds = root.findViewById<TextView>(R.id.prompt_seconds)
    private val title = root.findViewById<TextView>(R.id.text_next)
    private val hint = root.findViewById<TextView>(R.id.prompt_hint)
    private val skip = SkipClipController()
    private val next = NextUp()
    private var ended = false
    private var shownSeconds = -1

    fun reset() {
        skip.reset()
        resetNext()
    }

    fun resetNext() {
        ended = false
        next.reset()
        hide()
    }

    fun bind(clips: List<SkipSegment?>?, episodeSkip: JsonElement?) {
        skip.bind(clips, episodeSkip)
    }

    fun suspendPrompts() {
        skip.suspendPrompt()
        next.pause()
        hide()
    }

    fun cancel(): Boolean {
        if (panel.visibility != View.VISIBLE) return false
        if (!skip.cancel()) next.cancel()
        hide()
        return true
    }

    fun confirmSkip(player: Player): Boolean {
        if (panel.visibility != View.VISIBLE || skip.active == null) return false
        hide()
        skip.takeTarget(player.currentPosition, player.duration)?.let(seek)
        return true
    }

    /** The existing end policy (pause/exit) applies only when there is no continuation. */
    fun onEnded(): Boolean {
        if (skip.active != null) {
            skip.suspendPrompt()
            hide()
        }
        // Keep a visible cancellation target across the last frame. Replaying resets this run.
        ended = true
        return next.cancelled || next.prepare(resolveNext)
    }

    fun tick(player: Player, now: Long, mayShow: Boolean, skipEnabled: Boolean) {
        val atEnd = player.playbackState == Player.STATE_ENDED
        if (ended && !atEnd) resetNext()
        val duration = player.duration
        if (!mayShow || (atEnd && (!ended || !player.playWhenReady)) ||
            (!atEnd && (!player.isPlaying || duration <= 0))) {
            suspendPrompts()
            return
        }
        val position = player.currentPosition
        if (!atEnd && skipEnabled) {
            val time = skip.tick(position, duration, now)
            if (time != null) {
                next.pause()
                if (time == 0) {
                    hide()
                    skip.takeTarget(position, duration)?.let(seek)
                } else {
                    val op = skip.active?.clipType == SkipClipController.TYPE_OP
                    show(time, if (op) "自动跳过片头" else "自动跳过片尾", R.string.skip_controls)
                }
                return
            }
        } else skip.suspendPrompt()

        val time = next.tick(now, duration - position, player.playbackParameters.speed, atEnd, resolveNext)
        if (time == null) hide() else show(time, next.plan?.title.orEmpty(), R.string.next_controls)
    }

    private fun show(time: Int, label: String, hintId: Int) {
        if (time != shownSeconds) seconds.text = panel.resources.getString(R.string.prompt_seconds, time)
        shownSeconds = time
        if (title.text != label) title.text = label
        if (hint.tag != hintId) {
            hint.setText(hintId)
            hint.tag = hintId
        }
        panel.visibility = View.VISIBLE
    }

    private fun hide() {
        panel.visibility = View.GONE
    }
}
