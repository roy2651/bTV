package tv.bbll.revive.ui.player

import tv.bbll.revive.model.player.DashInfoModel
import tv.bbll.revive.model.player.DashMediaModel
import tv.bbll.revive.model.player.PlayInfoModel

internal enum class VideoSupport { NONE, SOFTWARE, HARDWARE }
internal enum class AudioKind(val priority: Int) { AAC(0), DOLBY(1), FLAC(2), ATMOS(3) }

internal data class AudioTrack(
    val media: DashMediaModel,
    val kind: AudioKind,
    val supported: Boolean
) {
    val id get() = media.id
    val label: String get() = when (kind) {
        AudioKind.ATMOS -> "杜比全景声"
        AudioKind.DOLBY -> "杜比音频"
        AudioKind.FLAC -> "Hi-Res 无损"
        AudioKind.AAC -> when (id) {
            30280 -> "AAC 192K"
            30232 -> "AAC 132K"
            30216 -> "AAC 64K"
            else -> if (media.bandwidth > 0) "AAC ${media.bandwidth / 1000}K" else "音轨 $id"
        }
    }
}

internal data class VodDevice(
    val displayWidth: Int,
    val dolbyVision: Boolean,
    val hdr: Boolean,
    val videoSupport: (DashMediaModel) -> VideoSupport,
    val audioSupport: (AudioKind) -> Boolean,
    val profile: DecoderProfile = DecoderProfile.STANDARD
) {
    // DASH returns the whole catalog. Single-URL sources negotiate one quality with the server.
    val requestQuality get() = when {
        displayWidth >= 7680 -> 127
        displayWidth >= 3840 && dolbyVision -> 126
        displayWidth >= 3840 && hdr -> 125
        displayWidth >= 3840 -> 120
        displayWidth >= 1920 -> 116
        else -> 74
    }

    fun supportsRange(qn: Int) = when (qn) {
        126 -> dolbyVision
        125 -> hdr
        else -> true
    }
}

/** The drawer and player consume the same snapshot. No URL is inferred from an account flag. */
internal data class VodStreams(
    val video: DashMediaModel?,
    val quality: Int,
    val audio: AudioTrack?,
    val audioTracks: List<AudioTrack>,
    val unsupportedQualities: Set<Int>
)

internal object StreamSelector {
    fun select(
        info: PlayInfoModel,
        choice: SourceChoice,
        preferredCodec: String,
        device: VodDevice
    ): VodStreams? {
        val videos = info.playableVideos()
        if (videos.isEmpty()) {
            if (info.durl?.firstOrNull()?.url.isNullOrBlank() ||
                !device.supportsRange(info.quality) || choice.audioId != null ||
                (choice.quality != null && choice.quality != info.quality)
            ) return null
            val unsupported = setOf(125, 126).filterNot(device::supportsRange).toSet()
            return VodStreams(null, info.quality, null, emptyList(), unsupported)
        }
        val support = videos.associateWith {
            if (device.supportsRange(it.id)) device.videoSupport(it) else VideoSupport.NONE
        }
        val available = videos.filter { support[it] != VideoSupport.NONE }
        val unsupported = videos.map { it.id }.toSet() - available.map { it.id }.toSet()
        val candidates = if (choice.quality != null) {
            available.filter { it.id == choice.quality }
        } else {
            // Prefer native detail. A decodable larger stream is still available manually.
            available.filter { it.longEdge() <= device.displayWidth }.ifEmpty { available }
        }
        // Some TV SoCs expose system software decoders for 4K/8K that cannot
        // sustain playback. Only automatic mode may prefer a lower hardware tier.
        val stable = if (choice.quality == null && device.profile != DecoderProfile.STANDARD) {
            candidates.filter { support[it] == VideoSupport.HARDWARE || it.longEdge() <= 1920 }
                .ifEmpty { candidates }
        } else candidates
        val video = stable.maxWithOrNull(
            compareBy<DashMediaModel> { it.longEdge() }
                .thenBy { it.id }
                .thenBy { support[it] }
                .thenBy { matchesCodec(it, preferredCodec) }
                .thenBy { it.bandwidth }
        ) ?: return null

        val tracks = audioTracks(info.dash, device.audioSupport)
        val audio = tracks.firstOrNull { it.supported && (choice.audioId == null || choice.audioId == it.id) }
        if (audio == null && (choice.audioId != null || tracks.isNotEmpty())) return null
        return VodStreams(video, video.id, audio, tracks, unsupported)
    }

    // Precompute decoder support off the UI thread. The active tier may change before an error.
    fun compatibilityOptions(info: PlayInfoModel, selected: VodStreams?, device: VodDevice): List<VodStreams> {
        if (selected?.video == null) return emptyList()
        val audio = selected.audioTracks.firstOrNull { it.kind == AudioKind.AAC && it.supported } ?: selected.audio
        return info.playableVideos().asSequence()
            .filter { it.id <= selected.quality && device.supportsRange(it.id) }
            .filter {
                if (matchesCodec(it, "AVC")) device.videoSupport(it) != VideoSupport.NONE
                else device.profile != DecoderProfile.STANDARD && matchesCodec(it, "HEVC") &&
                    device.videoSupport(it) == VideoSupport.HARDWARE
            }
            .sortedWith(compareByDescending<DashMediaModel> { it.id }.thenByDescending { matchesCodec(it, "AVC") })
            .distinctBy { it.id to matchesCodec(it, "AVC") }
            .map { selected.copy(video = it, quality = it.id, audio = audio) }.toList()
    }

    fun aacFallback(current: VodStreams): VodStreams? {
        val track = current.audioTracks.firstOrNull { it.supported && it.kind == AudioKind.AAC }
        if (track == null || current.audio == null || current.audio.kind == AudioKind.AAC) return null
        return current.copy(audio = track)
    }

    fun fallback(current: VodStreams, options: List<VodStreams>): VodStreams? {
        val video = current.video ?: return null
        val compatible = options.firstOrNull {
            it.quality <= current.quality && it.video != null && it.video.longEdge() <= video.longEdge() &&
                it.video != video
        }
        return compatible ?: aacFallback(current)
    }

    private fun DashMediaModel.longEdge(): Int = maxOf(width, height).takeIf { it > 0 } ?: when (id) {
        127 -> 7680
        126, 125, 120 -> 3840
        116, 112, 80 -> 1920
        74, 64 -> 1280
        32 -> 854
        16 -> 640
        else -> 0
    }

    private fun matchesCodec(stream: DashMediaModel, preferredCodec: String): Boolean {
        val codecs = stream.codecs.orEmpty().lowercase()
        return when (preferredCodec.uppercase()) {
            "HEVC", "H265" -> stream.codecid == 12 || codecs.startsWith("hev") || codecs.startsWith("hvc")
            "AVC", "H264" -> stream.codecid == 7 || codecs.startsWith("avc")
            "AV1" -> stream.codecid == 13 || codecs.startsWith("av01")
            else -> false
        }
    }

    private fun audioTracks(dash: DashInfoModel, supports: (AudioKind) -> Boolean): List<AudioTrack> {
        val tracks = mutableListOf<AudioTrack>()
        fun add(track: DashMediaModel?, kind: AudioKind) {
            if (track == null || track.playableURLs().isEmpty()) return
            val codecs = track.codecs.orEmpty().lowercase()
            val format = when {
                codecs.startsWith("ec+3") || "joc" in codecs -> AudioKind.ATMOS
                codecs.startsWith("ec-3") || track.id == 30250 -> AudioKind.DOLBY
                codecs.startsWith("flac") || track.id == 30251 -> AudioKind.FLAC
                else -> kind
            }
            tracks += AudioTrack(track, format, supports(format))
        }
        dash.dolby?.audio.orEmpty().forEach { add(it, AudioKind.DOLBY) }
        add(dash.flac?.audio, AudioKind.FLAC)
        dash.audio.orEmpty().forEach { add(it, AudioKind.AAC) }
        return tracks.distinctBy { it.id }.sortedWith(
            compareByDescending<AudioTrack> { it.kind.priority }
                .thenByDescending { it.media.bandwidth }
                .thenByDescending { it.id }
        )
    }
}
