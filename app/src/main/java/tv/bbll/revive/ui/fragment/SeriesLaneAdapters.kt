package tv.bbll.revive.ui.fragment

import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.RadioButton
import android.widget.RadioGroup
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import tv.bbll.revive.R
import tv.bbll.revive.model.series.timeline.TimeLineADayModel
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.ThemePalette

internal data class SeriesPosterCard(
    val title: String,
    val subtitle: String,
    val coverUrl: String,
    val badgeText: String,
    val badgeColorHex: String,
    val seasonId: Long,
    val epId: Long = 0L
)

internal sealed class SeriesLaneEntry {
    data class NormalLane(
        val moduleId: Long,
        val title: String,
        val moreSeriesType: Int, // > 0 means clickable to open AllSeriesFragment
        val items: List<SeriesPosterCard>
    ) : SeriesLaneEntry()

    data class TimelineLane(
        val days: List<TimeLineADayModel> // index 0 = 最近更新, 1..7 = 周一..周日
    ) : SeriesLaneEntry()
}

/**
 * Vertical lane list adapter for [SeriesLaneFragment], supporting standard 3:4 poster rows
 * and the interactive 8-slot bangumi timeline row.
 */
internal class SeriesLaneAdapter(
    private val onCardClick: (SeriesPosterCard) -> Unit,
    private val onMoreClick: (Int) -> Unit,
    private val onFirstLaneFocused: () -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val entries = mutableListOf<SeriesLaneEntry>()
    private val seenTitles = HashSet<String>()
    private val sharedPool = RecyclerView.RecycledViewPool()

    fun clear() {
        entries.clear()
        seenTitles.clear()
        notifyDataSetChanged()
    }

    fun insertAt(index: Int, entry: SeriesLaneEntry) {
        val safeIdx = index.coerceIn(0, entries.size)
        entries.add(safeIdx, entry)
        notifyItemInserted(safeIdx)
    }

    fun appendLanes(newLanes: List<SeriesLaneEntry.NormalLane>) {
        val filtered = newLanes.filter { lane ->
            seenTitles.add(lane.title)
        }
        if (filtered.isEmpty()) return
        val start = entries.size
        entries.addAll(filtered)
        notifyItemRangeInserted(start, filtered.size)
    }

    override fun getItemViewType(position: Int): Int = when (entries[position]) {
        is SeriesLaneEntry.NormalLane -> VIEW_TYPE_NORMAL
        is SeriesLaneEntry.TimelineLane -> VIEW_TYPE_TIMELINE
    }

    class NormalLaneVH(itemView: View, pool: RecyclerView.RecycledViewPool) : RecyclerView.ViewHolder(itemView) {
        val titleTv: AppCompatTextView = itemView.findViewById(R.id.top_title)
        val moreTv: AppCompatTextView = itemView.findViewById(R.id.button_more)
        val rowRv: RecyclerView = itemView.findViewById(R.id.recyclerView)

        init {
            val dp = itemView.resources.displayMetrics.density
            rowRv.layoutManager = LinearLayoutManager(itemView.context, LinearLayoutManager.HORIZONTAL, false)
            rowRv.setRecycledViewPool(pool)
            rowRv.setHasFixedSize(true)
            rowRv.clipChildren = false
            rowRv.clipToPadding = false
            rowRv.setPadding((8f * dp).toInt(), 0, (24f * dp).toInt(), (10f * dp).toInt())
        }
    }

    class TimelineLaneVH(itemView: View, pool: RecyclerView.RecycledViewPool) : RecyclerView.ViewHolder(itemView) {
        val titleTv: AppCompatTextView = itemView.findViewById(R.id.top_title)
        val radioGroup: RadioGroup = itemView.findViewById(R.id.radio_group)
        val rowRv: RecyclerView = itemView.findViewById(R.id.recyclerView)
        val emptyImg: View = itemView.findViewById(R.id.image_empty)
        val radioButtons: List<RadioButton> = listOf(
            itemView.findViewById(R.id.button_radio_0),
            itemView.findViewById(R.id.button_radio_1),
            itemView.findViewById(R.id.button_radio_2),
            itemView.findViewById(R.id.button_radio_3),
            itemView.findViewById(R.id.button_radio_4),
            itemView.findViewById(R.id.button_radio_5),
            itemView.findViewById(R.id.button_radio_6),
            itemView.findViewById(R.id.button_radio_7)
        )
        var selectedDayIndex: Int = 0

        init {
            val dp = itemView.resources.displayMetrics.density
            titleTv.isFocusable = false
            titleTv.isClickable = false
            rowRv.layoutManager = LinearLayoutManager(itemView.context, LinearLayoutManager.HORIZONTAL, false)
            rowRv.setRecycledViewPool(pool)
            rowRv.setHasFixedSize(true)
            rowRv.clipChildren = false
            rowRv.clipToPadding = false
            rowRv.setPadding((8f * dp).toInt(), 0, (24f * dp).toInt(), (10f * dp).toInt())
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_TYPE_TIMELINE) {
            val v = inflater.inflate(R.layout.cell_lane_series_time_line, parent, false)
            TimelineLaneVH(v, sharedPool)
        } else {
            val v = inflater.inflate(R.layout.cell_lane_scrollable, parent, false)
            NormalLaneVH(v, sharedPool)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val entry = entries[position]) {
            is SeriesLaneEntry.NormalLane -> bindNormalLane(holder as NormalLaneVH, entry, position)
            is SeriesLaneEntry.TimelineLane -> bindTimelineLane(holder as TimelineLaneVH, entry)
        }
    }

    private fun bindNormalLane(holder: NormalLaneVH, lane: SeriesLaneEntry.NormalLane, position: Int) {
        holder.titleTv.text = lane.title
        holder.titleTv.setTextColor(Color.WHITE)

        if (lane.moreSeriesType > 0) {
            holder.moreTv.visibility = View.VISIBLE
            holder.moreTv.isFocusable = false
            holder.titleTv.isFocusable = true
            holder.titleTv.isClickable = true
            holder.titleTv.setOnClickListener { onMoreClick(lane.moreSeriesType) }
            holder.moreTv.setOnClickListener { onMoreClick(lane.moreSeriesType) }
            holder.titleTv.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus && position == 0) onFirstLaneFocused()
            }
        } else {
            holder.moreTv.visibility = View.GONE
            holder.titleTv.isFocusable = false
            holder.titleTv.isClickable = false
            holder.titleTv.setOnClickListener(null)
        }

        holder.rowRv.adapter = PosterRowAdapter(
            items = lane.items,
            onClick = onCardClick,
            onAnyCardFocused = if (position == 0) onFirstLaneFocused else null
        )
    }

    private fun bindTimelineLane(holder: TimelineLaneVH, lane: SeriesLaneEntry.TimelineLane) {
        fun showDay(dayIdx: Int) {
            holder.selectedDayIndex = dayIdx
            val day = lane.days.getOrNull(dayIdx)
            val eps = day?.episodes.orEmpty()
            if (eps.isEmpty()) {
                holder.emptyImg.visibility = View.VISIBLE
                holder.rowRv.visibility = View.GONE
            } else {
                holder.emptyImg.visibility = View.GONE
                holder.rowRv.visibility = View.VISIBLE
                val cards = eps.map { ep ->
                    val dayLabel = WEEKDAY_LABELS.getOrNull(ep.dayOfWeek).orEmpty()
                    val badge = if (dayLabel.isNotEmpty() && !ep.pub_time.isNullOrBlank()) {
                        "$dayLabel ${ep.pub_time}"
                    } else {
                        ep.pub_time.orEmpty()
                    }
                    val sub = if (ep.delay == 1 && !ep.delay_reason.isNullOrBlank()) {
                        ep.delay_reason.orEmpty()
                    } else if (!ep.pub_index.isNullOrBlank()) {
                        "更新到${ep.pub_index}"
                    } else {
                        ""
                    }
                    SeriesPosterCard(
                        title = ep.title.orEmpty(),
                        subtitle = sub,
                        coverUrl = ep.cover.orEmpty().ifEmpty { ep.square_cover.orEmpty() },
                        badgeText = badge,
                        badgeColorHex = "#CCFB7299",
                        seasonId = ep.season_id,
                        epId = if (ep.published == 1) ep.episode_id else 0L
                    )
                }
                holder.rowRv.adapter = PosterRowAdapter(cards, onCardClick, null)
            }
        }

        holder.radioButtons.forEachIndexed { idx, rb ->
            rb.setOnCheckedChangeListener(null)
            rb.isChecked = (idx == holder.selectedDayIndex)
            rb.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    rb.isChecked = true
                    showDay(idx)
                }
                v.animate().scaleX(if (hasFocus) 1.06f else 1f).scaleY(if (hasFocus) 1.06f else 1f).setDuration(80L).start()
            }
            rb.setOnClickListener {
                rb.isChecked = true
                showDay(idx)
            }
        }
        showDay(holder.selectedDayIndex)
    }

    override fun getItemCount(): Int = entries.size

    companion object {
        private const val VIEW_TYPE_NORMAL = 0
        private const val VIEW_TYPE_TIMELINE = 1
        private val WEEKDAY_LABELS = listOf("", "周一", "周二", "周三", "周四", "周五", "周六", "周日")
    }
}

internal class PosterRowAdapter(
    private val items: List<SeriesPosterCard>,
    private val onClick: (SeriesPosterCard) -> Unit,
    private val onAnyCardFocused: (() -> Unit)?
) : RecyclerView.Adapter<PosterRowAdapter.VH>() {

    class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val clickView: View = itemView.findViewById(R.id.click_view)
        val image: AppCompatImageView = itemView.findViewById(R.id.imageView)
        val badge: AppCompatTextView = itemView.findViewById(R.id.text_badge)
        val title: AppCompatTextView = itemView.findViewById(R.id.textView)
        val sub: AppCompatTextView = itemView.findViewById(R.id.text_sub)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.cell_series, parent, false)
        val vh = VH(v)
        val radiusPx = 8f * parent.resources.displayMetrics.density
        vh.image.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        vh.image.clipToOutline = true
        return vh
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val dp = holder.itemView.resources.displayMetrics.density
        holder.title.text = item.title
        holder.title.setTextColor(Color.WHITE)
        holder.sub.text = item.subtitle
        holder.sub.setTextColor(Color.parseColor("#B8FFFFFF"))

        if (item.badgeText.isNotEmpty()) {
            holder.badge.visibility = View.VISIBLE
            holder.badge.text = item.badgeText
            holder.badge.setTextColor(Color.WHITE)
            val bgColor = runCatching {
                if (item.badgeColorHex.startsWith("#")) Color.parseColor(item.badgeColorHex)
                else throw IllegalArgumentException()
            }.getOrElse {
                when {
                    item.badgeText.contains("会员") -> Color.parseColor("#FFFB7299")
                    item.badgeText.contains("独家") || item.badgeText.contains("出品") -> Color.parseColor("#FF00A1D6")
                    else -> Color.parseColor("#FFFB7299")
                }
            }
            holder.badge.background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadii = floatArrayOf(0f, 0f, 8f * dp, 8f * dp, 0f, 0f, 6f * dp, 6f * dp)
            }
        } else {
            holder.badge.visibility = View.GONE
        }

        val placeholderRes = ThemePalette.videoPlaceholderRes(holder.image.context)
        holder.image.setBackgroundResource(placeholderRes)
        val thumb = ImageUrlUtils.posterThumb(holder.image.context, item.coverUrl)
        Glide.with(holder.image.context)
            .load(thumb.url)
            .override(thumb.width, thumb.height)
            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
            .placeholder(placeholderRes)
            .error(placeholderRes)
            .centerCrop()
            .dontAnimate()
            .into(holder.image)

        holder.clickView.setOnClickListener { onClick(item) }
        holder.clickView.setOnFocusChangeListener { v, hasFocus ->
            if (hasFocus) onAnyCardFocused?.invoke()
            val scale = if (hasFocus) 1.05f else 1.0f
            v.animate().scaleX(scale).scaleY(scale).setDuration(90L).withLayer().start()
        }
    }

    override fun getItemCount(): Int = items.size
}
