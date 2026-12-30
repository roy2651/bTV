package tv.bbll.revive.ui.adapter

import android.graphics.Outline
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
    val pubTimestampSec: Long = 0L
) {
    val isLive: Boolean get() = kind == MediaKind.LIVE
}

class VideoGridAdapter(
    private val itemWidthPx: Int = 0,
    private val onLongClick: ((MediaCardItem) -> Boolean)? = null,
    private val onClick: (MediaCardItem) -> Unit
) : RecyclerView.Adapter<VideoGridAdapter.VH>() {

    private val items = mutableListOf<MediaCardItem>()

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
                val scale = if (focused) 1.025f else 1f
                cover.animate().scaleX(scale).scaleY(scale).setDuration(110).start()
            }
        }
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
