package tv.bbll.revive.ui.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import tv.bbll.revive.model.player.DashMediaModel

/** Query the same decoder list used by the renderer, including codec profile, size and rate. */
@OptIn(UnstableApi::class)
internal object VodDeviceDetector {
    fun detect(context: Context): VodDevice {
        val display = (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
        val width = if (Build.VERSION.SDK_INT >= 23 && display != null) {
            runCatching { display.mode.let { maxOf(it.physicalWidth, it.physicalHeight) } }.getOrNull()
        } else null
        @Suppress("DEPRECATION")
        val hdrTypes = runCatching {
            when {
                Build.VERSION.SDK_INT >= 34 -> display?.mode?.supportedHdrTypes
                Build.VERSION.SDK_INT >= 24 -> display?.hdrCapabilities?.supportedHdrTypes
                else -> null
            }
        }.getOrNull()
        val output = runCatching {
            AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null)
        }.getOrNull()
        val audio = AudioKind.values().associateWith { kind ->
            when (kind) {
                AudioKind.AAC -> true
                AudioKind.FLAC -> hasDecoder(MimeTypes.AUDIO_FLAC)
                AudioKind.ATMOS, AudioKind.DOLBY -> {
                    val mime = if (kind == AudioKind.ATMOS) MimeTypes.AUDIO_E_AC3_JOC else MimeTypes.AUDIO_E_AC3
                    val format = Format.Builder().setSampleMimeType(mime).setSampleRate(48000).build()
                    hasDecoder(mime) || runCatching {
                        output?.isPassthroughPlaybackSupported(format, AudioAttributes.DEFAULT) == true
                    }.getOrDefault(false)
                }
            }
        }
        return VodDevice(
            displayWidth = width ?: context.resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) },
            dolbyVision = Build.VERSION.SDK_INT >= 24 &&
                hdrTypes?.contains(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) == true &&
                hasDecoder(MimeTypes.VIDEO_DOLBY_VISION),
            hdr = Build.VERSION.SDK_INT >= 24 && hdrTypes?.any {
                it == Display.HdrCapabilities.HDR_TYPE_HDR10 || it == Display.HdrCapabilities.HDR_TYPE_HLG ||
                    (Build.VERSION.SDK_INT >= 29 && it == Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS)
            } == true,
            videoSupport = ::videoSupport,
            audioSupport = { audio[it] == true }
        )
    }

    private fun hasDecoder(mime: String) = runCatching {
        MediaCodecSelector.DEFAULT.getDecoderInfos(mime, false, false).isNotEmpty()
    }.getOrDefault(false)

    private fun videoSupport(stream: DashMediaModel): VideoSupport {
        val declared = stream.codecs?.let(MimeTypes::getVideoMediaMimeType)
        val mime = when {
            stream.id == 126 -> MimeTypes.VIDEO_DOLBY_VISION
            declared != null -> declared
            stream.codecid == 12 -> MimeTypes.VIDEO_H265
            stream.codecid == 13 -> MimeTypes.VIDEO_AV1
            else -> MimeTypes.VIDEO_H264
        }
        val format = Format.Builder().setSampleMimeType(mime).apply {
            if (stream.width > 0 && stream.height > 0) setWidth(stream.width).setHeight(stream.height)
            val parts = stream.frame_rate.orEmpty().split('/')
            val rate = (parts.first().toFloatOrNull() ?: 0f) / (parts.getOrNull(1)?.toFloatOrNull() ?: 1f)
            if (rate.isFinite() && rate > 0f) setFrameRate(rate)
            if (declared == mime) setCodecs(stream.codecs)
        }.build()
        val fallback = if (mime == MimeTypes.VIDEO_H264 && stream.id <= 80) {
            VideoSupport.SOFTWARE
        } else VideoSupport.NONE
        val decoders = runCatching {
            MediaCodecSelector.DEFAULT.getDecoderInfos(mime, false, false)
        }.getOrNull() ?: return fallback
        return decoders.filter { runCatching { it.isFormatSupported(format) }.getOrDefault(false) }
            .maxOfOrNull { if (it.hardwareAccelerated) VideoSupport.HARDWARE else VideoSupport.SOFTWARE }
            ?: VideoSupport.NONE
    }
}
