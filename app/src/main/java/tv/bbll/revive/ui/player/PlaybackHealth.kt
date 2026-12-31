package tv.bbll.revive.ui.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tv.bbll.revive.model.player.PlayInfoModel
import java.util.Locale

/** Normalize only host names for scoring. Signed URLs are kept intact and never logged. */
internal class LineOrder {
    private val penalty = mutableMapOf<String, Int>()
    fun sort(urls: List<String>): List<String> = urls.filter { it.isNotBlank() }.distinct()
        .sortedBy { penalty[it.toHttpUrlOrNull()?.host] ?: 0 }.take(4)
    fun failed(url: String?) {
        val host = url?.toHttpUrlOrNull()?.host ?: return
        penalty[host] = (penalty[host] ?: 0) + 1
    }

    fun routes(info: PlayInfoModel, streams: VodStreams): List<Route> {
        val single = info.durl?.firstOrNull()
        val video = sort(streams.video?.playableURLs() ?: (listOfNotNull(single?.url) + single?.backup_url.orEmpty()))
        val audio = sort(streams.audio?.media?.playableURLs().orEmpty())
        if (audio.isEmpty()) return video.map { Route(it, null) }
        // Change both tracks first, then try mixed pairs if their primary hosts differ.
        val pairs = video.flatMapIndexed { v, url -> audio.mapIndexed { a, sound ->
            (if (a == v) v else 10 + v + a) to Route(url, sound)
        } }
        return pairs.sortedBy { it.first }.map { it.second }.take(6)
    }
}

internal class Route(val video: String, val audio: String?)

internal class AdaptiveQuality {
    private var since = 0L
    private var starved = 0
    private var healthy = 0
    fun reset(now: Long) {
        since = now
        starved = 0
        healthy = 0
    }

    /** Sample once a second. Low buffer alone is normal near EOF or right after a seek. */
    fun step(now: Long, buffer: Long, bandwidth: Long, required: Long, next: Long?,
             buffering: Boolean, automatic: Boolean): Int {
        if (!automatic || required <= 0 || now - since < 8_000) {
            starved = 0
            healthy = 0
            return 0
        }
        starved = if (buffer < 2500 && (buffering || bandwidth in 1 until required)) starved + 1 else 0
        healthy = if (buffer >= 15_000 && next != null && next > 0 && bandwidth > next * 1.6) healthy + 1 else 0
        val change = when {
            starved >= 3 -> -1
            healthy >= 15 && now - since >= 45_000 -> 1
            else -> 0
        }
        if (change != 0) reset(now)
        return change
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PlaybackHealth : AnalyticsListener, TransferListener {
    // A progressive HTTP stream can stay open for minutes without a bandwidth event.
    // Use short active transfer windows too. Exclude idle time when the buffer is full.
    private var start = 0L
    private var last = 0L
    private var bytes = 0L
    @Volatile var bandwidth = 0L
        private set
    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

    @Synchronized override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (!isNetwork) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (start == 0L || now - last > 1800) {
            start = now
            bytes = 0
        }
        last = now
        bytes += bytesTransferred
        val elapsed = now - start
        if (elapsed >= 500 || (elapsed >= 100 && bytes >= 512_000)) {
            val estimate = bytes * 8000L / elapsed
            bandwidth = if (bandwidth == 0L) estimate else (bandwidth * 2 + estimate) / 3
            bytes = 0
            start = now
        }
    }

    private var video = ""
    private var audio = ""
    override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int,
                                     totalBytesLoaded: Long, bitrateEstimate: Long) {
        if (bitrateEstimate > 0 && totalBytesLoaded > 0) bandwidth = bitrateEstimate
    }
    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
                                           initializedTimestampMs: Long, initializationDurationMs: Long) {
        video = decoderName
    }
    override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
                                           initializedTimestampMs: Long, initializationDurationMs: Long) {
        audio = decoderName
    }
    override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) { video = "" }
    override fun onAudioDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) { audio = "" }

    private fun number(value: Double) = String.format(Locale.ROOT, "%.1f", value)
    private fun codec(f: Format?) = f?.codecs?.takeIf { it.isNotEmpty() } ?: f?.sampleMimeType ?: "—"
    private fun rate(bits: Long) = if (bits > 0) number(bits / 1e6) + " Mbps" else "—"
    fun report(p: ExoPlayer, live: Boolean, streams: VodStreams?, index: Int, total: Int): String {
        val v = p.videoFormat
        val a = p.audioFormat
        val parts = streams?.video?.frame_rate.orEmpty().split("/")
        val sourceFps = (parts.first().toDoubleOrNull() ?: 0.0) / (parts.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0 } ?: 1.0)
        val fps = v?.frameRate?.takeIf { it > 0 }?.let { number(it.toDouble()) }
            ?: sourceFps.takeIf { it > 0 }?.let(::number) ?: "—"
        val hdr = when {
            v?.sampleMimeType == "video/dolby-vision" -> "杜比视界"
            v?.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR PQ"
            v?.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> "HDR HLG"
            v?.colorInfo?.colorTransfer == C.COLOR_TRANSFER_SDR -> "SDR"
            else -> "动态范围未知"
        }
        val size = if (v != null && v.width > 0) "${v.width} × ${v.height}" else "—"
        val bits = v?.bitrate?.takeIf { it > 0 } ?: streams?.video?.bandwidth ?: 0
        val sound = a?.bitrate?.takeIf { it > 0 } ?: streams?.audio?.media?.bandwidth ?: 0
        val line = if (total > 0) "线路 ${index + 1}/$total" else "连接中"
        val offset = p.currentLiveOffset
        val latency = if (offset >= 0) "距直播点 ${number(offset / 1000.0)} 秒" else "直播延迟未知"
        return listOf(
            "$size   $fps fps   $hdr",
            "视频  ${codec(v)}   ${rate(bits.toLong())}", video.ifBlank { "—" },
            "音频  ${codec(a)}   " + if (sound > 0) "${sound / 1000} kbps" else "—", audio.ifBlank { "—" },
            "估算带宽 ${rate(bandwidth)}   $line",
            "缓冲 ${number(p.totalBufferedDuration / 1000.0)} 秒   丢帧 ${p.videoDecoderCounters?.droppedBufferCount ?: 0}",
            if (live) latency else ""
        ).joinToString("\n").trim()
    }
}
