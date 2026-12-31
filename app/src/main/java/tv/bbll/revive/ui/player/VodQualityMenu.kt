package tv.bbll.revive.ui.player

import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.model.player.DashMediaModel
import tv.bbll.revive.model.player.PlayInfoModel
import tv.bbll.revive.model.video.quality.VideoQuality

/** Menu and media source must agree on which DASH representations have an address. */
internal fun PlayInfoModel.playableVideos(): List<DashMediaModel> =
    dash?.video.orEmpty().filterNotNull().filter { it.playableURLs().isNotEmpty() }

internal object VodQualityMenu {
    const val TITLE = "画质与音轨"
    const val AUDIO_TITLE = "音轨"
    fun title(audio: AudioTrack?) = if (audio != null) TITLE else "画质"

    data class Menu(
        val choice: SourceChoice,
        val qualityLabel: String,
        val qualities: List<Row>,
        val audio: AudioTrack?,
        val audioTracks: List<AudioTrack>
    )

    private val usuallyPremium = setOf(112, 116, 120, 125, 126, 127)

    fun shortLabel(info: PlayInfoModel?, qn: Int): String {
        if (VideoQuality.values().any { it.code == qn }) return AppPreferences.qualityLabel(qn)
        // Unknown quality IDs are not pixel heights. Prefer the platform's short label.
        return info?.support_formats?.firstOrNull { it?.quality == qn }?.display_desc
            .orEmpty().ifBlank { "画质" }
    }

    data class Row(
        val quality: Int,
        val title: String,
        val hint: String,
        val current: Boolean,
        val selectable: Boolean
    )

    private fun String?.flag(): Boolean? = when (this?.lowercase()) {
        "1", "true" -> true
        "0", "false" -> false
        else -> null
    }

    fun rows(
        info: PlayInfoModel,
        current: Int,
        loggedIn: Boolean,
        vip: Boolean?,
        unsupported: Set<Int> = emptySet()
    ): List<Row> {
        val formats = info.support_formats.orEmpty().filterNotNull().associateBy { it.quality }
        val descriptions = info.accept_quality.orEmpty().zip(info.accept_description.orEmpty()).toMap()
        val streams = info.playableVideos().mapTo(mutableSetOf()) { it.id }
        val singleUrl = streams.isEmpty() && !info.durl?.firstOrNull()?.url.isNullOrBlank()
        val advertised = formats.keys + info.accept_quality.orEmpty().filterNotNull()
        return (advertised + streams + current).filter { it > 0 }.sortedDescending().map { qn ->
            val format = formats[qn]
            val title = format?.new_description.orEmpty().ifBlank {
                descriptions[qn].orEmpty().ifBlank {
                    listOfNotNull(format?.display_desc, format?.superscript).joinToString(" ").trim()
                        .ifBlank { shortLabel(info, qn) }
                }
            }
            val needsVip = format?.needVip.flag() ?: if (format?.superscript == "大会员") true else null
            val needsLogin = format?.needLogin.flag()
            val actual = qn == current
            val available = actual || qn in streams
            // A DURL response only describes the requested stream. Other qualities need a new request.
            val vipRequired = needsVip == true && (!loggedIn || vip == false)
            val mayRequest = singleUrl && !vipRequired && !(needsLogin == true && !loggedIn)
            val incompatible = !actual && qn in unsupported && (available || mayRequest)
            val hint = when {
                incompatible -> "设备不支持"
                available && needsVip == true -> "大会员"
                available -> ""
                vipRequired -> "需大会员"
                needsLogin == true && !loggedIn -> "需登录"
                needsVip == true && vip == null -> if (mayRequest) "按确定验证会员" else "会员状态待确认"
                mayRequest -> "按确定切换"
                needsVip == null && vip != true && qn in usuallyPremium -> "通常需大会员"
                !loggedIn && needsLogin != false -> "登录后确认"
                else -> "暂不可用"
            }
            Row(qn, title, hint, actual, !incompatible && (available || mayRequest))
        }
    }
}
