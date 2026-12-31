package tv.bbll.revive.ui.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import tv.bbll.revive.network.LiveSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import tv.bbll.revive.model.player.PlayInfoModel

/**
 * Builds Media3 [MediaSource] instances for Bilibili VOD (DASH / DURL) and Live streams.
 */
@OptIn(UnstableApi::class)
object PlayerMediaSourceBuilder {

    data class BuiltSource(
        val mediaSource: MediaSource,
        val debugSummary: String
    )

    internal fun buildVodSource(
        info: PlayInfoModel,
        userAgent: String,
        streams: VodStreams,
        route: Route,
        health: PlaybackHealth
    ): BuiltSource? {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setTransferListener(health)
            .setConnectTimeoutMs(5500)
            .setReadTimeoutMs(9000)
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to "https://www.bilibili.com",
                    "Origin" to "https://www.bilibili.com"
                )
            )

        val videoStream = streams.video
        if (videoStream != null) {
            val videoUrl = route.video
            val audioStream = streams.audio?.media
            val videoSource = ProgressiveMediaSource.Factory(httpFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(videoUrl)))

            val audioUrl = route.audio
            val source: MediaSource = if (audioUrl != null) {
                val audioSource = ProgressiveMediaSource.Factory(httpFactory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(audioUrl)))
                MergingMediaSource(videoSource, audioSource)
            } else {
                videoSource
            }
            val debug = "DASH ${videoStream.width}x${videoStream.height} ${videoStream.codecs} / audio=${audioStream?.id ?: 0}"
            return BuiltSource(source, debug)
        }

        val url = route.video
        if (!url.isNullOrBlank()) {
            val source = ProgressiveMediaSource.Factory(httpFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(url)))
            return BuiltSource(source, "DURL qn=${info.quality}")
        }
        return null
    }

    internal fun buildLiveSource(line: LiveSource, userAgent: String, roomId: Long, health: PlaybackHealth): MediaSource {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setTransferListener(health)
            .setConnectTimeoutMs(6000)
            .setReadTimeoutMs(10000)
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(mapOf(
                "Referer" to "https://live.bilibili.com/$roomId",
                "Origin" to "https://live.bilibili.com"
            ))
        val item = MediaItem.fromUri(line.url)
        return if (line.hls) HlsMediaSource.Factory(httpFactory).createMediaSource(item)
        else ProgressiveMediaSource.Factory(httpFactory).createMediaSource(item)
    }
}
