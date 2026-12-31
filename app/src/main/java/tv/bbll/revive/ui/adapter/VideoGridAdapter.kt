package tv.bbll.revive.ui.adapter

import android.graphics.Outline
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import tv.bbll.revive.R
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.ThemePalette

// Limit large counts to four digits so a unit is never replaced by an ellipsis.
internal fun compactCardCount(value: String): String {
    val unit = value.lastOrNull()
    if (unit != '万' && unit != '亿') return value
    val number = value.dropLast(1)
    return if (number.endsWith(".0") || number.substringBefore('.').length >= 4) {
        number.substringBefore('.') + unit
    } else value
}

enum class MediaKind { VIDEO, PGC, LIVE, USER, UNSUPPORTED }

data class MediaCardItem(
    val title: String,
    val coverUrl: String,
    val upName: String,
    val pubTimeText: String = "",
    val playCountText: String = "",
    val danmakuText: String = "",
    val durationText: String = "",
    val bvid: String = "",
    val aid: Long = 0L,
    val cid: Long = 0L,
    val resumeSec: Long = 0L,
    val seasonId: Long = 0L,
    val epId: Long = 0L,
    val kind: MediaKind = MediaKind.VIDEO,
    val upMid: String = "",
    val feedId: FeedEntryId? = null,
    val roomId: Long = 0L,
    val watched: Boolean = false,
    val badge: String = "",
    val pubTimestampSec: Long = 0L,
    val progressPercent: Int = 0,
    val partCount: Int = 0
) {
    val isLive: Boolean get() = kind == MediaKind.LIVE
    internal val seasonCard get() = seasonId > 0 && (epId == 0L || feedId is FeedEntryId.Following)

    internal fun progressEntry(history: List<tv.bbll.revive.model.WatchEntry>): tv.bbll.revive.model.WatchEntry? {
        if (kind != MediaKind.PGC && kind != MediaKind.VIDEO) return null
        val fromHistory = feedId is FeedEntryId.History
        return history.firstOrNull {
            it.matches(aid, bvid, if (seasonCard) 0 else epId, seasonId, if (fromHistory) cid else 0) &&
                (!fromHistory || it.time >= pubTimestampSec)
        }
    }

    // Watch-later deletion removes the entire upload, even if only one part finished.
    internal fun canClearFromLater(history: List<tv.bbll.revive.model.WatchEntry>) =
        feedId is FeedEntryId.WatchLater && kind == MediaKind.VIDEO && watched && partCount == 1 &&
            history.none { it.matches(aid, bvid) && !it.finished }
}

class VideoGridAdapter(
    private val itemWidthPx: Int = 0,
    private val onLongClick: ((MediaCardItem) -> Boolean)? = null,
    private val onClick: (MediaCardItem) -> Unit
) : RecyclerView.Adapter<VideoGridAdapter.VH>(), KoinComponent {
    private val library: tv.bbll.revive.data.WatchLibrary by inject()

    private val items = mutableListOf<MediaCardItem>()

    fun snapshot() = items.toList()

    fun refreshProgress(grid: RecyclerView) {
        for (i in 0 until grid.childCount) {
            val holder = grid.getChildViewHolder(grid.getChildAt(i)) as? VH ?: continue
            items.getOrNull(holder.bindingAdapterPosition)?.let { progress(holder, it) }
        }
    }

    private fun progress(holder: VH, item: MediaCardItem) {
        val mark = item.progressEntry(library.history())
        val done = mark?.finished ?: item.watched
        holder.bar.progress = mark?.percent ?: if (done) 100 else item.progressPercent
        holder.bar.visibility = if (holder.bar.progress > 0) View.VISIBLE else View.GONE
        val watchedLabel = when {
            !done -> null
            item.seasonCard -> "本集已看完"
            item.partCount > 1 -> "本 P 已看完"
            else -> "已看完"
        }
        holder.badge.text = listOfNotNull(item.badge.takeIf { it.isNotEmpty() }, watchedLabel).joinToString(" · ")
        holder.badge.visibility = if (holder.badge.text.isBlank()) View.GONE else View.VISIBLE
    }

    fun removeItem(id: FeedEntryId): Int {
        val position = items.removeById(id)
        if (position >= 0) notifyItemRemoved(position)
        return position
    }

    fun submitList(newItems: List<MediaCardItem>, append: Boolean = false) {
        if (!append) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        } else {
            val start = items.size
            items.addAll(newItems)
            notifyItemRangeInserted(start, newItems.size)
        }
    }

    fun prependList(newItems: List<MediaCardItem>) {
        if (newItems.isEmpty()) return
        items.addAll(0, newItems)
        notifyItemRangeInserted(0, newItems.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.cell_video, parent, false)
        if (itemWidthPx > 0) {
            view.layoutParams = RecyclerView.LayoutParams(itemWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val vh = VH(view)
        val radiusPx = 10f * parent.resources.displayMetrics.density
        vh.image.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
            }
        }
        vh.image.clipToOutline = true
        return vh
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        progress(holder, item)
        holder.title.text = item.title
        holder.owner.text = if (item.pubTimeText.isNotEmpty() && item.upName.isNotEmpty()) {
            "${item.upName} · ${item.pubTimeText}"
        } else {
            item.upName.ifEmpty { item.pubTimeText }
        }
        holder.playCount.text = compactCardCount(item.playCountText)
        holder.danmakuCount.text = compactCardCount(item.danmakuText)
        holder.playCount.visibility = if (item.playCountText.isBlank()) View.GONE else View.VISIBLE
        holder.playIcon.visibility = holder.playCount.visibility
        holder.danmakuCount.visibility = if (item.danmakuText.isBlank()) View.GONE else View.VISIBLE
        holder.danmakuIcon.visibility = holder.danmakuCount.visibility
        holder.duration.apply {
            text = if (item.isLive) {
                listOf("直播", item.durationText.takeUnless { it == "直播" }).filterNotNull()
                    .filter { it.isNotBlank() }.joinToString(" · ")
            } else item.durationText
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
            setBackgroundResource(if (item.isLive) R.drawable.tv_live_badge else 0)
            val inset = if (item.isLive) (4 * resources.displayMetrics.density).toInt() else 0
            setPadding(inset, inset / 2, inset, inset / 2)
        }

        val placeholderRes = ThemePalette.videoPlaceholderRes(holder.image.context)
        holder.image.setBackgroundResource(placeholderRes)
        val thumb = ImageUrlUtils.videoThumb(holder.image.context, item.coverUrl)
        Glide.with(holder.image.context)
            .load(thumb.url)
            .override(thumb.width, thumb.height)
            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
            .placeholder(placeholderRes)
            .error(placeholderRes)
            .centerCrop()
            .dontAnimate()
            .into(holder.image)

        holder.clickView.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onClick(items[pos])
        }
        holder.clickView.isLongClickable = (onLongClick != null)
        if (onLongClick != null) {
            holder.clickView.setOnLongClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onLongClick.invoke(items[pos]) else false
            }
        } else {
            holder.clickView.setOnLongClickListener(null)
        }
    }

    override fun onViewRecycled(holder: VH) {
        Glide.with(holder.image.context.applicationContext).clear(holder.image)
        holder.cover.animate().cancel()
        holder.cover.scaleX = 1f
        holder.cover.scaleY = 1f
        super.onViewRecycled(holder)
    }

    override fun getItemCount(): Int = items.size

    class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val clickView: View = itemView.findViewById(R.id.click_view)
        val cover: View = itemView.findViewById(R.id.tv_cover)
        init {
            clickView.setOnFocusChangeListener { _, focused ->
                // Draw the focus ring immediately. Skip transient zooms when holding the D-pad.
                cover.animate().cancel()
                val scale = if (focused) 1.025f else 1f
                if (cover.scaleX != scale) {
                    cover.animate().scaleX(scale).scaleY(scale)
                        .setStartDelay(if (focused) 45L else 0L)
                        .setDuration(if (focused) 100L else 70L)
                        .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                }
            }
        }
        val bar: android.widget.ProgressBar = itemView.findViewById(R.id.progressBar)
        val badge: android.widget.TextView = itemView.findViewById(R.id.card_status)
        val image: AppCompatImageView = itemView.findViewById(R.id.imageView)
        val title: AppCompatTextView = itemView.findViewById(R.id.textView)
        val owner: AppCompatTextView = itemView.findViewById(R.id.textView_owner)
        val playIcon: View = itemView.findViewById(R.id.icon_play_count)
        val danmakuIcon: View = itemView.findViewById(R.id.icon_danmaku)
        val playCount: AppCompatTextView = itemView.findViewById(R.id.text_play_count)
        val danmakuCount: AppCompatTextView = itemView.findViewById(R.id.text_danmaku_count)
        val duration: AppCompatTextView = itemView.findViewById(R.id.text_duration)
    }

}
