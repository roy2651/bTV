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
import tv.bbll.revive.model.player.DashMediaModel
import tv.bbll.revive.model.player.PlayInfoModel

/**
 * Builds Media3 [MediaSource] instances for Bilibili VOD (DASH / DURL) and Live streams.
 */
@OptIn(UnstableApi::class)
object PlayerMediaSourceBuilder {

    data class BuiltSource(
        val mediaSource: MediaSource,
        val debugSummary: String,
        val quality: Int
    )

    fun buildVodSource(
        info: PlayInfoModel,
        userAgent: String,
        selectedQuality: Int,
        preferredCodec: String,
        preferredAudioQuality: String
    ): BuiltSource? {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to "https://www.bilibili.com",
                    "Origin" to "https://www.bilibili.com"
                )
            )

        val dash = info.dash
        val videos = info.playableVideos()
        if (dash != null && videos.isNotEmpty()) {
            val videoStream: DashMediaModel = StreamSelector.selectVideoStream(
                videos,
                selectedQuality,
                preferredCodec
            ) ?: return null
            val videoUrl = videoStream.playableURLs().first()
            val audioStream = StreamSelector.selectAudioStream(dash, preferredAudioQuality)
            val videoSource = ProgressiveMediaSource.Factory(httpFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(videoUrl)))

            val audioUrl = audioStream?.playableURLs()?.firstOrNull()
            val source: MediaSource = if (audioUrl != null) {
                val audioSource = ProgressiveMediaSource.Factory(httpFactory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(audioUrl)))
                MergingMediaSource(videoSource, audioSource)
            } else {
                videoSource
            }
            val debug = "DASH ${videoStream.width}x${videoStream.height} ${videoStream.codecs} / audio=${audioStream?.id ?: 0}"
            return BuiltSource(source, debug, videoStream.id)
        }

        val url = info.durl?.firstOrNull()?.url
        if (!url.isNullOrBlank()) {
            val source = ProgressiveMediaSource.Factory(httpFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(url)))
            return BuiltSource(source, "DURL qn=${info.quality}", info.quality)
        }
        return null
    }

    internal fun buildLiveSource(line: LiveSource, userAgent: String, roomId: Long): MediaSource {
        val httpFactory = DefaultHttpDataSource.Factory()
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
