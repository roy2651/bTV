package tv.bbll.revive.ui.player

import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.model.video.detail.VideoDetailModel
import tv.bbll.revive.ui.adapter.MediaCardItem

/**
 * Pure playback continuation & adjacent-episode resolution logic shared by unit tests and player.
 */
object ContinuationPlanner {

    sealed class NextAction {
        data class PlayPgcEpisode(
            val epId: Long,
            val seasonId: Long,
            val aid: Long,
            val bvid: String,
            val cid: Long,
            val title: String,
            val isPgcEp: Boolean
        ) : NextAction()

        data class PlayVideoPage(
            val aid: Long,
            val bvid: String,
            val cid: Long,
            val title: String,
            val reloadDetail: Boolean
        ) : NextAction()

        data class OpenRecommended(
            val bvid: String,
            val aid: Long,
            val cid: Long,
            val title: String,
            val upName: String
        ) : NextAction()
    }

    data class CurrentContext(
        val isLive: Boolean = false,
        val aid: Long = 0L,
        val bvid: String = "",
        val cid: Long = 0L,
        val epId: Long = 0L,
        val seasonId: Long = 0L,
        val pgcDetail: EpisodesDetailModel? = null,
        val videoDetail: VideoDetailModel? = null,
        val relatedCards: List<MediaCardItem> = emptyList()
    )

    fun resolveOnEnded(
        continuationPlayType: Int,
        ctx: CurrentContext
    ): NextAction? = when (continuationPlayType) {
        AppPreferences.CONTINUATION_RECOMMENDED -> {
            resolveRecommended(ctx) ?: resolveAdjacent(ctx, delta = +1, includePvSections = false)
        }
        AppPreferences.CONTINUATION_PLAYLIST_NEXT -> {
            resolveAdjacent(ctx, delta = +1, includePvSections = false)
        }
        AppPreferences.CONTINUATION_EPISODE_AND_PV -> {
            resolveAdjacent(ctx, delta = +1, includePvSections = true)
        }
        else -> null
    }

    fun resolveRecommended(ctx: CurrentContext): NextAction.OpenRecommended? {
        val nextCard = ctx.relatedCards.firstOrNull {
            (it.bvid.isNotEmpty() && it.bvid != ctx.bvid) || (it.aid > 0L && it.aid != ctx.aid)
        }
        if (nextCard != null) {
            return NextAction.OpenRecommended(
                bvid = nextCard.bvid,
                aid = nextCard.aid,
                cid = nextCard.cid,
                title = nextCard.title,
                upName = nextCard.upName
            )
        }
        val fallback = ctx.videoDetail?.related.orEmpty().firstOrNull {
            (!it.bvid.isNullOrEmpty() && it.bvid != ctx.bvid) || (it.aid > 0L && it.aid != ctx.aid)
        }
        if (fallback != null) {
            return NextAction.OpenRecommended(
                bvid = fallback.bvid.orEmpty(),
                aid = fallback.aid,
                cid = fallback.cid,
                title = fallback.title.orEmpty(),
                upName = fallback.owner?.name.orEmpty()
            )
        }
        return null
    }

    internal const val REPEAT_ONE = -1

    internal fun cycleMode(current: Int): Int = when (current) {
        AppPreferences.CONTINUATION_NONE -> AppPreferences.CONTINUATION_PLAYLIST_NEXT
        REPEAT_ONE -> AppPreferences.CONTINUATION_NONE
        else -> REPEAT_ONE
    }

    internal fun pgcEpisodes(
        pgcDetail: EpisodesDetailModel,
        seasonId: Long,
        includePvSections: Boolean
    ): List<NextAction.PlayPgcEpisode> {
        val seasonTitle = pgcDetail.season_title.orEmpty()
        val combined = mutableListOf<NextAction.PlayPgcEpisode>()
        pgcDetail.episodes.orEmpty().filterNotNull().forEach { ep ->
            if (ep.id <= 0L || (!includePvSections && ep.badge in setOf("预告", "花絮", "PV"))) return@forEach
            val epTitle = listOfNotNull(ep.title, ep.long_title)
                .filter { it.isNotBlank() }.distinct().joinToString(" ").ifEmpty { "第 ${combined.size + 1} 集" }
            combined.add(
                NextAction.PlayPgcEpisode(
                    epId = ep.id,
                    seasonId = seasonId,
                    aid = ep.aid,
                    bvid = ep.bvid.orEmpty(),
                    cid = ep.cid,
                    title = listOf(seasonTitle, epTitle).filter { it.isNotEmpty() }.joinToString(" - "),
                    isPgcEp = true
                )
            )
        }
        if (includePvSections) {
            pgcDetail.section.orEmpty().filterNotNull().forEach { sec ->
                val secTitle = sec.title.orEmpty()
                sec.episodes.orEmpty().filterNotNull().forEach pv@{ pv ->
                    if (pv.id <= 0L && pv.aid <= 0L && pv.bvid.isNullOrEmpty()) return@pv
                    val pvTitle = pv.title.orEmpty()
                    combined.add(
                        NextAction.PlayPgcEpisode(
                            epId = pv.id,
                            seasonId = seasonId,
                            aid = pv.aid,
                            bvid = pv.bvid.orEmpty(),
                            cid = pv.cid,
                            title = listOf(seasonTitle, secTitle, pvTitle)
                                .filter { it.isNotEmpty() }
                                .joinToString(" - "),
                            isPgcEp = pv.id > 0L
                        )
                    )
                }
            }
        }
        return combined
    }

    fun resolveAdjacent(
        ctx: CurrentContext,
        delta: Int,
        includePvSections: Boolean
    ): NextAction? {
        if (ctx.isLive) return null
        val pgcDetail = ctx.pgcDetail
        if (pgcDetail != null && (ctx.epId > 0L || ctx.seasonId > 0L)) {
            val combined = pgcEpisodes(pgcDetail, ctx.seasonId, includePvSections)
            if (combined.size > 1) {
                val idx = combined.indexOfFirst {
                    (ctx.epId > 0L && it.epId == ctx.epId) ||
                        (ctx.cid > 0L && it.cid == ctx.cid)
                }
                val next = if (idx >= 0) combined.getOrNull(idx + delta) else null
                if (next != null) return next
            }
        }

        val pages = ctx.videoDetail?.view?.pages.orEmpty().filterNotNull()
        if (pages.size > 1) {
            val idx = pages.indexOfFirst { it.cid == ctx.cid }
            val next = if (idx >= 0) pages.getOrNull(idx + delta) else null
            if (next != null) {
                return NextAction.PlayVideoPage(
                    aid = ctx.aid,
                    bvid = ctx.bvid,
                    cid = next.cid,
                    title = "P${idx + delta + 1}  ${next.part.orEmpty()}",
                    reloadDetail = false
                )
            }
        }

        val ugcEps = ctx.videoDetail?.view.collectionEpisodes()
        if (ugcEps.size > 1) {
            val idx = ugcEps.indexOfFirst { it.cid == ctx.cid || (it.aid > 0L && it.aid == ctx.aid) }
            val next = if (idx >= 0) ugcEps.getOrNull(idx + delta) else null
            if (next != null) {
                return NextAction.PlayVideoPage(
                    aid = next.aid,
                    bvid = next.bvid.orEmpty(),
                    cid = next.cid,
                    title = next.title.orEmpty(),
                    reloadDetail = true
                )
            }
        }
        return null
    }
}
