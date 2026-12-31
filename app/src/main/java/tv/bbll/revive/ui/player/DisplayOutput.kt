package tv.bbll.revive.ui.player

import android.os.Build
import android.view.Display
import android.view.SurfaceView
import android.view.Window
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(UnstableApi::class)
internal class DisplayOutput(
    private val window: Window,
    private val surface: SurfaceView,
    private val scope: CoroutineScope,
    val state: OutputState
) {
    var profile = DecoderProfile.STANDARD
    private var mode = OutputPolicy.OFF
    private var savedMode: Int? = null
    private var requested: Int? = null
    private var targetHz: Float? = null
    private var requestedFps: Float? = null
    private var lastProbe = -1L
    private var probe: Job? = null
    private var passthrough = "检测中"

    fun configure(player: ExoPlayer, selection: Int) {
        mode = selection
        restore()
        val seamless = selection == OutputPolicy.SEAMLESS
        player.setVideoChangeFrameRateStrategy(if (seamless) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
            else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
        if (!seamless && Build.VERSION.SDK_INT >= 30) runCatching {
            surface.holder.surface.takeIf { it.isValid }?.setFrameRate(0f, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
        }
    }

    // A mode change may blank older TVs. Use it only after explicit opt-in.
    fun match(player: ExoPlayer, declaredFps: String?, live: Boolean) {
        if (Build.VERSION.SDK_INT < 23 || mode != OutputPolicy.MATCH || live) return
        if (player.playbackState == androidx.media3.common.Player.STATE_ENDED || player.playerError != null) {
            restore()
            return
        }
        if (!player.isPlaying) return
        val fps = player.videoFormat?.frameRate?.takeIf { it in 10f..240f }
            ?: OutputPolicy.frameRate(declaredFps) ?: return restore()
        runCatching { applyMode(surface.display ?: return, fps) }.onFailure { restore() }
    }

    @RequiresApi(23)
    private fun applyMode(display: Display, fps: Float) {
        if (requested != null && window.attributes.preferredDisplayModeId != requested) {
            savedMode = null
            requestedFps = null
            requested = null
            targetHz = null
            return
        }
        fun Display.Mode.info() = OutputPolicy.Mode(modeId, physicalWidth, physicalHeight, refreshRate)
        val current = display.mode
        val compatible = display.supportedModes.filter { candidate ->
            Build.VERSION.SDK_INT < 34 || current.supportedHdrTypes.all { it in candidate.supportedHdrTypes }
        }
        val chosen = OutputPolicy.match(fps, current.info(), compatible.map { it.info() }) ?: return restore()
        if (chosen.id == requested) return
        if (chosen.id == current.modeId) {
            if (requestedFps != null && requestedFps != fps) restore()
            return
        }
        val params = window.attributes
        if (savedMode == null) savedMode = params.preferredDisplayModeId
        params.preferredDisplayModeId = chosen.id
        window.attributes = params
        requestedFps = fps
        requested = chosen.id
        targetHz = chosen.hz
    }

    fun restore() {
        if (Build.VERSION.SDK_INT >= 23) savedMode?.let { old ->
            runCatching {
                val params = window.attributes
                if (params.preferredDisplayModeId == requested) {
                    params.preferredDisplayModeId = old
                    window.attributes = params
                }
            }
        }
        savedMode = null
        requestedFps = null
        requested = null
        targetHz = null
    }

    @Suppress("DEPRECATION")
    private fun displayInfo(display: Display): String {
        val types = when {
            Build.VERSION.SDK_INT >= 34 -> display.mode.supportedHdrTypes
            Build.VERSION.SDK_INT >= 24 -> display.hdrCapabilities.supportedHdrTypes
            else -> null
        }
        val names = types?.toList()?.mapNotNull {
            when (it) {
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "杜比视界"
                Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
                Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                else -> null
            }
        }.orEmpty()
        fun hz(rate: Float) = String.format(Locale.ROOT, "%.2f Hz", rate)
        val target = targetHz?.let { " · 请求 " + hz(it) }.orEmpty()
        val size = if (Build.VERSION.SDK_INT >= 23) display.mode.let { "${it.physicalWidth}×${it.physicalHeight}  " } else ""
        val actualHz = if (Build.VERSION.SDK_INT >= 23) display.mode.refreshRate else display.refreshRate
        val headroom = if (Build.VERSION.SDK_INT >= 34) runCatching {
            if (display.isHdrSdrRatioAvailable) String.format(Locale.ROOT, " · HDR/SDR %.2f×", display.hdrSdrRatio)
            else ""
        }.getOrDefault("") else ""
        return "屏幕  $size${hz(actualHz)}$target$headroom\n屏幕支持  " +
            names.joinToString(" / ").ifBlank { "未报告 HDR" }
    }

    // Query the current output route, not just the existence of a decoder.
    private fun probeAudio() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (probe?.isActive == true || lastProbe >= 0 && now - lastProbe < 5_000) return
        lastProbe = now
        val context = surface.context.applicationContext
        probe = scope.launch {
            passthrough = withContext(Dispatchers.Default) {
                runCatching {
                    val attrs = AudioAttributes.DEFAULT
                    val caps = AudioCapabilities.getCapabilities(context, attrs, null)
                    listOf("AC-3" to MimeTypes.AUDIO_AC3, "DD+" to MimeTypes.AUDIO_E_AC3,
                        "DD+ JOC" to MimeTypes.AUDIO_E_AC3_JOC, "DTS" to MimeTypes.AUDIO_DTS)
                        .filter { (_, mime) ->
                            caps.isPassthroughPlaybackSupported(Format.Builder().setSampleMimeType(mime)
                                .setSampleRate(48000).build(), attrs)
                        }.joinToString(" / ") { it.first }.ifEmpty { "未检测到支持" }
                }.getOrDefault("系统未报告")
            }
        }
    }

    fun report(): String {
        probeAudio()
        val display = runCatching { surface.display?.let(::displayInfo) }.getOrNull() ?: "屏幕信息未知"
        val panel = if (state.video == "SDR") "" else " · 面板模式无法确认"
        return listOf(display, "解码输出  ${state.video}$panel",
            "音频输出  ${state.audio} · ${OutputPolicy.delayLabel(state.delayMs)}",
            "直通能力  $passthrough", "解码策略  ${profile.label}").joinToString("\n")
    }
}
