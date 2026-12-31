package tv.bbll.revive.ui.adapter

import tv.bbll.revive.model.favorite.FavoriteMediaModel
import tv.bbll.revive.model.lane.LaneItemModel
import tv.bbll.revive.model.live.LiveRoomItem
import tv.bbll.revive.model.search.SearchItemModel
import tv.bbll.revive.model.search.SearchType
import tv.bbll.revive.model.series.SeriesModel
import tv.bbll.revive.model.video.HistoryVideoModel
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.util.FormatUtils

/**
 * Centralized mappers from Bilibili API POJOs / ext models to UI [MediaCardItem].
 */
object MediaCardMapper {

    fun fromVideo(v: VideoModel, fallbackUpName: String = ""): MediaCardItem {
        val epId = v.epid.takeIf { it > 0 } ?: v.bangumi?.ep_id ?: 0L
        val seasonId = v.bangumi?.season?.season_id ?: 0L
        val pubSec = if (v.pubdate > 0L) v.pubdate else v.pub_time
        return MediaCardItem(
            title = v.title.orEmpty(),
            coverUrl = if (!v.pic.isNullOrEmpty()) v.pic else v.cover.orEmpty(),
            upName = v.owner?.name.orEmpty().ifEmpty { fallbackUpName },
            pubTimeText = FormatUtils.formatRelativeTime(pubSec),
            upMid = v.owner?.mid.orEmpty(),
            playCountText = v.stat?.view?.let(FormatUtils::formatCount).orEmpty(),
            danmakuText = v.stat?.danmaku?.let(FormatUtils::formatCount).orEmpty(),
            durationText = FormatUtils.formatDuration(v.duration),
            bvid = v.bvid.orEmpty(),
            aid = v.aid.takeIf { it > 0 } ?: if (epId == 0L && seasonId == 0L) v.id else 0,
            cid = v.cid,
            kind = if (epId > 0 || seasonId > 0) MediaKind.PGC else MediaKind.VIDEO,
            seasonId = seasonId,
            epId = epId,
            pubTimestampSec = pubSec
        )
    }

    fun fromHistory(h: HistoryVideoModel): MediaCardItem {
        val history = h.history
        val business = history?.business.orEmpty()
        val kind = when (business) {
            "archive" -> MediaKind.VIDEO
            "live" -> MediaKind.LIVE
            "pgc" -> MediaKind.PGC
            else -> MediaKind.UNSUPPORTED
        }
        val oid = history?.oid ?: 0L
        val keyId = h.kid.takeIf { it > 0 } ?: oid
        val feedId = if (keyId > 0 && kind != MediaKind.UNSUPPORTED) {
            FeedEntryId.History("${business}_$keyId")
        } else null
        val progress = tv.bbll.revive.model.WatchEntry(position = h.progress, duration = h.duration)
        val durLabel = if (h.progress > 0L && h.duration > 0L) {
            "${FormatUtils.formatDuration(h.progress)}/${FormatUtils.formatDuration(h.duration)}"
        } else {
            FormatUtils.formatDuration(h.duration)
        }
        return MediaCardItem(
            title = h.title.orEmpty(),
            coverUrl = h.cover.orEmpty(),
            upName = h.author_name.orEmpty(),
            pubTimeText = FormatUtils.formatRelativeTime(h.view_at),
            durationText = if (kind == MediaKind.LIVE) "直播" else durLabel,
            kind = kind,
            bvid = if (kind == MediaKind.VIDEO) history?.bvid.orEmpty() else "",
            aid = if (kind == MediaKind.VIDEO) oid else 0L,
            cid = history?.cid ?: 0L,
            epId = if (kind == MediaKind.PGC) history?.epid ?: 0L else 0L,
            seasonId = if (kind == MediaKind.PGC) history?.seasonId?.takeIf { it > 0 } ?: oid else 0L,
            roomId = if (kind == MediaKind.LIVE) oid else 0L,
            upMid = h.author_mid.orEmpty(),
            resumeSec = if (kind == MediaKind.LIVE) 0L else progress.resume,
            pubTimestampSec = h.view_at,
            watched = progress.finished,
            progressPercent = progress.percent,
            feedId = feedId
        )
    }

    fun fromFavorite(m: FavoriteMediaModel, folderId: Long): MediaCardItem = MediaCardItem(
        title = m.title.orEmpty(),
        coverUrl = m.cover.orEmpty(),
        upName = m.upper?.name.orEmpty().ifBlank { m.authorName.orEmpty() },
        pubTimeText = FormatUtils.formatRelativeTime(m.favTime),
        durationText = FormatUtils.formatDuration(m.duration),
        bvid = m.bvid.orEmpty(),
        kind = if (m.type == 2 || !m.bvid.isNullOrBlank()) MediaKind.VIDEO else MediaKind.UNSUPPORTED,
        aid = if (m.type == 2) m.id else 0L,
        feedId = if (m.id > 0 && m.type > 0 && folderId > 0) {
            FeedEntryId.Favorite(folderId, m.id, m.type)
        } else null
    )

    fun fromWatchLater(v: VideoModel): MediaCardItem =
        fromVideo(v).copy(
            watched = v.progress < 0,
            progressPercent = tv.bbll.revive.model.WatchEntry(position = v.progress, duration = v.duration).percent,
            partCount = maxOf(v.videos, v.pages.orEmpty().size),
            resumeSec = v.progress.coerceAtLeast(0),
            feedId = v.aid.takeIf { it > 0 }?.let { FeedEntryId.WatchLater(it) }
        )

    fun fromLiveRoom(r: LiveRoomItem): MediaCardItem = MediaCardItem(
        title = r.title.orEmpty(),
        coverUrl = r.cover.orEmpty(),
        upName = r.uname.orEmpty(),
        playCountText = FormatUtils.formatCount(r.online),
        durationText = r.area_v2_name.orEmpty(),
        kind = MediaKind.LIVE,
        upMid = r.uid.orEmpty(),
        roomId = r.roomid
    )

    private val playLink = Regex("""/bangumi/play/(ss|ep)([0-9]+)(?=[/?#]|$)""")

    fun fromLaneItem(s: LaneItemModel): MediaCardItem {
        // Cinema recommendations can repeat the season number in episode_id. The two
        // ID spaces overlap, so looking that number up as an episode can play another show.
        val link = playLink.find(s.link.orEmpty().substringBefore('?').substringBefore('#'))
        val type = link?.groupValues?.get(1) ?: when (s.link_type) {
            3 -> "ss"
            6 -> "ep"
            else -> null
        }
        val target = link?.groupValues?.get(2)?.toLongOrNull()?.takeIf { it > 0 }
            ?: s.link_value.toLong().takeIf { it > 0 }
        val seasonId = if (type == "ss") target ?: s.season_id else s.season_id
        val episodeId = when {
            type == "ss" -> 0L
            type == "ep" && target != null -> target
            else -> s.epId.takeUnless { it == seasonId } ?: 0L
        }
        return MediaCardItem(
            title = s.title.orEmpty(),
            coverUrl = s.cover.orEmpty(),
            upName = s.subTitle.orEmpty().ifEmpty { s.desc.orEmpty() },
            durationText = s.new_ep?.index_show.orEmpty(),
            kind = MediaKind.PGC,
            epId = episodeId,
            seasonId = seasonId
        )
    }

    fun fromFollowingSeries(s: SeriesModel): MediaCardItem = MediaCardItem(
        title = s.title.orEmpty(),
        coverUrl = s.horizontal_cover_16_9.orEmpty().ifEmpty { s.cover.orEmpty() },
        upName = s.progress.orEmpty().ifEmpty { s.new_ep?.index_show.orEmpty() },
        durationText = s.badge.orEmpty(),
        kind = MediaKind.PGC,
        epId = s.first_ep.takeIf { it > 0 } ?: s.first_ep_info?.id ?: 0L,
        seasonId = s.season_id,
        feedId = s.season_id.takeIf { it > 0 }?.let { FeedEntryId.Following(it) }
    )

    fun fromUserVideo(v: BiliExtApi.UserVideoEntry, fallbackAuthor: String = ""): MediaCardItem = MediaCardItem(
        title = v.title,
        coverUrl = v.cover,
        upName = v.author.ifEmpty { fallbackAuthor },
        pubTimeText = FormatUtils.formatRelativeTime(v.createdSec),
        playCountText = FormatUtils.formatCount(v.playCount),
        danmakuText = FormatUtils.formatCount(v.danmakuCount),
        durationText = v.durationText,
        bvid = v.bvid,
        aid = v.aid,
        cid = 0L,
        pubTimestampSec = v.createdSec
    )

    fun fromCollectionVideo(v: BiliExtApi.CollectionVideoEntry, upName: String): MediaCardItem = MediaCardItem(
        title = v.title,
        coverUrl = v.cover,
        upName = upName,
        playCountText = FormatUtils.formatCount(v.viewCount),
        durationText = FormatUtils.formatDuration(v.durationSec),
        bvid = v.bvid,
        aid = v.aid,
        cid = 0L
    )

    fun fromSpaceDynamicVideo(v: BiliExtApi.SpaceDynamicVideo, upName: String): MediaCardItem = MediaCardItem(
        title = v.title,
        coverUrl = v.cover,
        upName = upName,
        playCountText = v.playText,
        danmakuText = v.danmakuText,
        durationText = v.durationText,
        bvid = v.bvid,
        aid = v.aid,
        cid = 0L
    )

    fun fromSearchItem(s: SearchItemModel, searchType: SearchType, cleanTitle: String): MediaCardItem {
        val kind = when (searchType) {
            SearchType.Animation, SearchType.FilmAndTv -> MediaKind.PGC
            SearchType.LiveRoom -> MediaKind.LIVE
            SearchType.User -> MediaKind.USER
            SearchType.Video -> MediaKind.VIDEO
        }
        val cover = when (searchType) {
            SearchType.User -> s.upic.orEmpty().ifEmpty { s.pic.orEmpty() }
            SearchType.Animation, SearchType.FilmAndTv, SearchType.LiveRoom -> s.cover.orEmpty().ifEmpty { s.pic.orEmpty() }
            else -> s.pic.orEmpty()
        }
        val ownerText = when (searchType) {
            SearchType.LiveRoom -> s.uname.orEmpty()
            SearchType.User -> s.desc.orEmpty()
            SearchType.Animation, SearchType.FilmAndTv -> s.index_show.orEmpty()
            else -> s.author.orEmpty()
        }
        return MediaCardItem(
            title = cleanTitle,
            coverUrl = cover,
            upName = ownerText,
            pubTimeText = if (searchType == SearchType.Video) FormatUtils.formatRelativeTime(s.pubdate) else "",
            playCountText = if (searchType == SearchType.Video) FormatUtils.formatCount(s.play) else "",
            danmakuText = if (searchType == SearchType.Video) FormatUtils.formatCount(s.video_review) else "",
            durationText = if (searchType == SearchType.Video) s.duration.orEmpty() else s.index_show.orEmpty(),
            kind = kind,
            upMid = s.mid.orEmpty(),
            bvid = if (kind == MediaKind.VIDEO) s.bvid.orEmpty() else "",
            aid = if (kind == MediaKind.VIDEO) s.aid.takeIf { it > 0 } ?: s.id else 0L,
            epId = if (kind == MediaKind.PGC) s.epId else 0L,
            seasonId = if (kind == MediaKind.PGC) s.pgc_season_id else 0L,
            roomId = s.roomid
        )
    }
}
