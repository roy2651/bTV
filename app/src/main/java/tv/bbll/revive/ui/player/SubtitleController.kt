package tv.bbll.revive.ui.player

import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import tv.bbll.revive.util.dp
import android.view.View
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tv.bbll.revive.network.BiliExtApi

/**
 * Loads Bilibili CC / AI JSON subtitles and renders time-synced cues into the player overlay.
 */
class SubtitleController(
    private val subtitleTextView: TextView,
    private val scope: CoroutineScope,
    private val extApi: BiliExtApi
) {
    private var position = 0
    private var controls = false
    private var previewUntil = 0L
    private var loadJob: Job? = null
    private var cues: List<BiliExtApi.SubtitleCue> = emptyList()
    private var enabled: Boolean = false
    private var loadedCid: Long = 0L
    private var cueJob: Job? = null
    private var tracks = emptyList<tv.bbll.revive.network.SubtitleTrack>()
    internal val names get() = tracks.map { it.name }
    var selected = 0
        private set
    var offsetMs = 0L

    fun select(index: Int) {
        val track = tracks.getOrNull(index) ?: return
        selected = index
        cueJob?.cancel()
        cues = emptyList()
        subtitleTextView.visibility = View.GONE
        cueJob = scope.launch {
            val found = extApi.loadCues(track)
            if (tracks.getOrNull(selected) === track) {
                cues = found
                if (enabled && found.isEmpty()) android.widget.Toast.makeText(
                    subtitleTextView.context, "此字幕暂时不可用", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun configure(isEnabled: Boolean, fontSizePref: Int, color: Int, placement: Int, preview: Boolean = false) {
        subtitleTextView.setTextColor(colors.getOrNull(color)?.second ?: colors.first().second)
        position = placement.takeIf { it in placements.indices } ?: 0
        subtitleTextView.gravity = Gravity.CENTER
        subtitleTextView.setShadowLayer(4f, 0f, 2f, android.graphics.Color.BLACK)
        layoutSubtitle()
        enabled = isEnabled
        // Map original BBLL preference (35..55) to readable TV sp size (~20..32sp)
        val spSize = (fontSizePref.coerceIn(30, 60) * 0.58f)
        subtitleTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize)
        if (enabled && cues.isEmpty() && cueJob?.isActive != true) select(selected)
        previewUntil = if (preview) android.os.SystemClock.elapsedRealtime() + 2200 else 0L
        if (preview) {
            subtitleTextView.text = "字幕效果预览"
            subtitleTextView.visibility = View.VISIBLE
        } else if (!enabled) {
            subtitleTextView.visibility = View.GONE
            subtitleTextView.text = ""
        }
    }

    fun onControlsChanged(visible: Boolean) {
        controls = visible
        layoutSubtitle()
    }

    private fun layoutSubtitle() {
        val context = subtitleTextView.context
        val params = subtitleTextView.layoutParams as FrameLayout.LayoutParams
        params.gravity = Gravity.CENTER_HORIZONTAL or if (position == 2) Gravity.TOP else Gravity.BOTTOM
        params.topMargin = if (position == 2) context.dp(56f) else 0
        params.bottomMargin = when {
            position == 2 -> 0
            controls -> context.dp(126f)
            position == 1 -> context.dp(85f)
            else -> context.dp(32f)
        }
        params.marginStart = context.dp(32f)
        params.marginEnd = params.marginStart
        subtitleTextView.layoutParams = params
    }

    fun load(aid: Long?, bvid: String?, cid: Long) {
        if (cid <= 0L) return
        if (cid == loadedCid && (tracks.isNotEmpty() || loadJob?.isActive == true)) return
        tracks = emptyList()
        selected = 0
        offsetMs = 0
        cueJob?.cancel()
        loadedCid = cid
        cues = emptyList()
        subtitleTextView.visibility = View.GONE
        loadJob?.cancel()
        loadJob = scope.launch {
            val fetched = extApi.fetchVideoSubtitles(aid, bvid, cid)
            if (loadedCid == cid) {
                tracks = fetched
                if (enabled) select(0)
            }
        }
    }

    fun onPositionTick(positionMs: Long) {
        if (previewUntil > 0 && android.os.SystemClock.elapsedRealtime() < previewUntil) return
        previewUntil = 0L
        if (!enabled || cues.isEmpty()) {
            if (subtitleTextView.visibility != View.GONE) {
                subtitleTextView.visibility = View.GONE
            }
            return
        }
        val active = findCueAt(cues, positionMs - offsetMs)
        if (active != null) {
            if (subtitleTextView.text != active.content) {
                subtitleTextView.text = active.content
            }
            if (subtitleTextView.visibility != View.VISIBLE) {
                subtitleTextView.visibility = View.VISIBLE
            }
        } else if (subtitleTextView.visibility != View.GONE) {
            subtitleTextView.visibility = View.GONE
        }
    }

    fun release() {
        loadJob?.cancel()
        loadJob = null
        cueJob?.cancel()
        tracks = emptyList()
        cues = emptyList()
        loadedCid = 0L
        previewUntil = 0L
        subtitleTextView.visibility = View.GONE
    }

    companion object {
        internal val colors = listOf(
            "白色" to 0xFFFFFFFF.toInt(), "暖黄" to 0xFFFFE584.toInt(),
            "浅蓝" to 0xFF89DFFF.toInt(), "薄荷绿" to 0xFF99F9C4.toInt()
        )
        internal val placements = listOf("底部", "底部上移", "顶部")

        fun findCueAt(cues: List<BiliExtApi.SubtitleCue>, positionMs: Long): BiliExtApi.SubtitleCue? {
            var lo = 0
            var hi = cues.lastIndex
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val c = cues[mid]
                when {
                    positionMs < c.fromMs -> hi = mid - 1
                    positionMs > c.toMs -> lo = mid + 1
                    else -> return c
                }
            }
            return null
        }
    }
}
