package tv.bbll.revive.ui.player

import android.content.Context
import android.media.MediaFormat
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.nio.ByteBuffer

/** Playback thread writes observations, main thread updates the delay. */
internal class OutputState {
    @Volatile var delayMs = 0
    @Volatile var video = "待检测"
    @Volatile var audio = "待检测"
}

@OptIn(UnstableApi::class)
internal class TvRenderersFactory(context: Context, private val outputState: OutputState) :
    DefaultRenderersFactory(context) {

    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean,
                                enableAudioTrackPlaybackParams: Boolean): AudioSink? {
        val sink = super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams) ?: return null
        return object : ForwardingAudioSink(sink) {
            override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
                super.configure(inputFormat, specifiedBufferSize, outputChannels)
                // This is what the renderer sends to AudioTrack. HDMI can still process it.
                outputState.audio = when (val mime = inputFormat.sampleMimeType) {
                    MimeTypes.AUDIO_RAW -> "PCM 解码"
                    null -> "未知"
                    else -> "压缩流 · " + mime.removePrefix("audio/")
                }
            }

            override fun reset() {
                outputState.audio = "待检测"
                super.reset()
            }
        }
    }

    override fun buildVideoRenderers(context: Context, extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector, enableDecoderFallback: Boolean,
        eventHandler: Handler, eventListener: VideoRendererEventListener, allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>) {
        out.add(object : MediaCodecVideoRenderer(context, codecAdapterFactory, mediaCodecSelector,
            allowedVideoJoiningTimeMs, enableDecoderFallback, eventHandler, eventListener,
            MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY) {

            override fun processOutputBuffer(positionUs: Long, elapsedRealtimeUs: Long,
                codec: MediaCodecAdapter?, buffer: ByteBuffer?, bufferIndex: Int, bufferFlags: Int,
                sampleCount: Int, bufferPresentationTimeUs: Long, isDecodeOnlyBuffer: Boolean,
                isLastBuffer: Boolean, format: Format): Boolean {
                // Keep the media clock, audio sink and presentation timestamps untouched.
                val clock = OutputPolicy.videoClock(positionUs, outputState.delayMs, playbackSpeed)
                return super.processOutputBuffer(clock, elapsedRealtimeUs, codec, buffer, bufferIndex,
                    bufferFlags, sampleCount, bufferPresentationTimeUs, isDecodeOnlyBuffer, isLastBuffer, format)
            }

            override fun onOutputFormatChanged(format: Format, mediaFormat: MediaFormat?) {
                super.onOutputFormatChanged(format, mediaFormat)
                val transfer = runCatching { mediaFormat?.getInteger("color-transfer") }.getOrNull()
                val range = when (transfer) {
                    C.COLOR_TRANSFER_ST2084 -> "HDR PQ"
                    C.COLOR_TRANSFER_HLG -> "HDR HLG"
                    C.COLOR_TRANSFER_SDR -> "SDR"
                    else -> "动态范围未报告"
                }
                val dolby = when {
                    codecInfo?.codecMimeType == MimeTypes.VIDEO_DOLBY_VISION -> "杜比视界解码 · "
                    format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> "基础层解码 · "
                    else -> ""
                }
                outputState.video = dolby + range
            }

            override fun onDisabled() {
                outputState.video = "待检测"
                super.onDisabled()
            }
        })
    }
}
