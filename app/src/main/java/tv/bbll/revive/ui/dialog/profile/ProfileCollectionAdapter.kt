package tv.bbll.revive.ui.dialog.profile

import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import tv.bbll.revive.R
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.util.ImageUrlUtils

/**
 * RecyclerView adapter for UGC Collections (合集) and Series (系列) inside
 * [tv.bbll.revive.ui.dialog.UserProfileDialog].
 */
class ProfileCollectionAdapter(
    private val dp: Float,
    private val focusColor: Int,
    private val activeColor: Int,
    private val onClick: (BiliExtApi.CollectionEntry) -> Unit
) : RecyclerView.Adapter<ProfileCollectionAdapter.VH>() {

    private val items = mutableListOf<BiliExtApi.CollectionEntry>()

    fun positionOf(entry: BiliExtApi.CollectionEntry) =
        items.indexOfFirst { it.id == entry.id && it.isSeason == entry.isSeason }

    fun submit(newItems: List<BiliExtApi.CollectionEntry>, append: Boolean) {
        if (!append) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        } else if (newItems.isNotEmpty()) {
            val start = items.size
            items.addAll(newItems)
            notifyItemRangeInserted(start, newItems.size)
        }
    }

    class VH(
        val card: LinearLayout,
        val cover: ImageView,
        val badge: TextView,
        val title: TextView,
        val meta: TextView,
        val normalBg: GradientDrawable,
        val focusedBg: GradientDrawable
    ) : RecyclerView.ViewHolder(card)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val normalBg = GradientDrawable().apply {
            setColor(Color.parseColor("#1FFFFFFF"))
            cornerRadius = 10f * dp
        }
        val focusedBg = GradientDrawable().apply {
            setColor(focusColor)
            cornerRadius = 10f * dp
        }
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            background = normalBg
            setPadding((10f * dp).toInt(), (10f * dp).toInt(), (12f * dp).toInt(), (10f * dp).toInt())
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = (10f * dp).toInt()
                bottomMargin = (10f * dp).toInt()
            }
        }
        val coverW = (136f * dp).toInt()
        val coverH = (78f * dp).toInt()
        val coverIv = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    o.setRoundRect(0, 0, v.width, v.height, 6f * dp)
                }
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(coverW, coverH).apply {
                marginEnd = (12f * dp).toInt()
            }
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val badgeTv = TextView(ctx).apply {
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(activeColor)
                cornerRadius = 4f * dp
            }
            setPadding((6f * dp).toInt(), (2f * dp).toInt(), (6f * dp).toInt(), (2f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val titleTv = TextView(ctx).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, (4f * dp).toInt(), 0, (2f * dp).toInt())
        }
        val metaTv = TextView(ctx).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#CCFFFFFF"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        col.addView(badgeTv)
        col.addView(titleTv)
        col.addView(metaTv)
        card.addView(coverIv)
        card.addView(col)
        return VH(card, coverIv, badgeTv, titleTv, metaTv, normalBg, focusedBg)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.badge.text = if (item.isSeason) "合集" else "系列"
        holder.title.text = item.title
        holder.meta.text = if (item.description.isNotEmpty()) {
            "共 ${item.total} 个视频 · ${item.description}"
        } else {
            "共 ${item.total} 个视频"
        }
        val url = ImageUrlUtils.normalizeHttps(item.cover)
        if (url.isNotEmpty()) {
            Glide.with(holder.cover.context)
                .load(url)
                .placeholder(R.drawable.video_placeholder_bg)
                .centerCrop()
                .into(holder.cover)
        } else {
            Glide.with(holder.cover).clear(holder.cover)
            holder.cover.setImageResource(R.drawable.video_placeholder_bg)
        }
        holder.card.background = if (holder.card.hasFocus()) holder.focusedBg else holder.normalBg
        holder.card.setOnFocusChangeListener { v, hasFocus ->
            v.background = if (hasFocus) holder.focusedBg else holder.normalBg
        }
        holder.card.setOnClickListener { onClick(item) }
    }

    override fun getItemCount(): Int = items.size
}
