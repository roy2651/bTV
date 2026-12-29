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
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import tv.bbll.revive.R
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.util.ImageUrlUtils

/**
 * RecyclerView adapter for the Dynamics tab inside [tv.bbll.revive.ui.dialog.UserProfileDialog],
 * supporting text posts, forwarded videos, multi-image galleries, comments, and long-press likes.
 */
class ProfileDynamicAdapter(
    private val dp: Float,
    private val focusColor: Int,
    private val activeColor: Int,
    private val accentColor: Int,
    private val onOpenComments: (BiliExtApi.SpaceDynamicEntry) -> Unit,
    private val onPlayVideo: (BiliExtApi.SpaceDynamicEntry, BiliExtApi.SpaceDynamicVideo) -> Unit,
    private val onViewImages: (List<String>, Int) -> Unit,
    private val onLongClickDynamic: (BiliExtApi.SpaceDynamicEntry, Int) -> Unit
) : RecyclerView.Adapter<ProfileDynamicAdapter.VH>() {

    private val items = mutableListOf<BiliExtApi.SpaceDynamicEntry>()

    fun submit(newItems: List<BiliExtApi.SpaceDynamicEntry>, append: Boolean) {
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
        val metaTv: TextView,
        val bodyTv: TextView,
        val origTv: TextView,
        val videoBox: LinearLayout,
        val videoCover: ImageView,
        val videoTitle: TextView,
        val videoMeta: TextView,
        val imagesRow: LinearLayout,
        val statTv: TextView,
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
            setColor(Color.parseColor("#33FFFFFF"))
            cornerRadius = 10f * dp
            setStroke((2f * dp).toInt(), focusColor)
        }
        val card = LinearLayout(ctx).apply {
            id = View.generateViewId()
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            isFocusable = true
            isClickable = true
            isLongClickable = true
            background = normalBg
            setPadding((14f * dp).toInt(), (12f * dp).toInt(), (14f * dp).toInt(), (12f * dp).toInt())
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10f * dp).toInt() }
        }
        val metaTv = TextView(ctx).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#99FFFFFF"))
        }
        val bodyTv = TextView(ctx).apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, (4f * dp).toInt(), 0, (4f * dp).toInt())
        }
        val origTv = TextView(ctx).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#CCFFFFFF"))
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#44000000"))
                cornerRadius = 6f * dp
            }
            setPadding((10f * dp).toInt(), (6f * dp).toInt(), (10f * dp).toInt(), (6f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (4f * dp).toInt(); bottomMargin = (4f * dp).toInt() }
            visibility = View.GONE
        }

        val videoNormalBg = GradientDrawable().apply {
            setColor(Color.parseColor("#44000000"))
            cornerRadius = 8f * dp
        }
        val videoFocusBg = GradientDrawable().apply {
            setColor(Color.parseColor("#66000000"))
            cornerRadius = 8f * dp
            setStroke((2.5f * dp).toInt(), focusColor)
        }
        val videoBox = LinearLayout(ctx).apply {
            id = View.generateViewId()
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            background = videoNormalBg
            setPadding((8f * dp).toInt(), (8f * dp).toInt(), (12f * dp).toInt(), (8f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6f * dp).toInt(); bottomMargin = (6f * dp).toInt() }
            visibility = View.GONE
            setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) videoFocusBg else videoNormalBg
            }
        }
        val coverW = (144f * dp).toInt()
        val coverH = (81f * dp).toInt()
        val videoCover = ImageView(ctx).apply {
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
        val videoCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val videoTitle = TextView(ctx).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val videoMeta = TextView(ctx).apply {
            textSize = 12f
            setTextColor(activeColor)
            setPadding(0, (4f * dp).toInt(), 0, 0)
        }
        videoCol.addView(videoTitle)
        videoCol.addView(videoMeta)
        videoBox.addView(videoCover)
        videoBox.addView(videoCol)

        val imagesRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            visibility = View.GONE
            val pad = (4f * dp).toInt()
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (4f * dp).toInt(); bottomMargin = (4f * dp).toInt() }
        }

        val statTv = TextView(ctx).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#88AABBCC"))
            setPadding(0, (4f * dp).toInt(), 0, 0)
        }

        card.addView(metaTv)
        card.addView(bodyTv)
        card.addView(origTv)
        card.addView(videoBox)
        card.addView(imagesRow)
        card.addView(statTv)

        return VH(card, metaTv, bodyTv, origTv, videoBox, videoCover, videoTitle, videoMeta, imagesRow, statTv, normalBg, focusedBg)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.metaTv.text = listOf(item.pubTime, item.pubAction).filter { it.isNotEmpty() }.joinToString(" · ")
        if (item.text.isNotEmpty()) {
            holder.bodyTv.text = item.text
            holder.bodyTv.visibility = View.VISIBLE
        } else {
            holder.bodyTv.visibility = View.GONE
        }
        if (item.origSummary.isNotEmpty()) {
            holder.origTv.text = item.origSummary
            holder.origTv.visibility = View.VISIBLE
        } else {
            holder.origTv.visibility = View.GONE
        }

        val mediaFocusables = mutableListOf<View>()
        val v = item.video ?: item.origVideo
        val isForwardedVid = (item.video == null && item.origVideo != null)
        if (v != null) {
            holder.videoBox.visibility = View.VISIBLE
            holder.videoTitle.text = if (isForwardedVid && item.origAuthorName.isNotEmpty()) {
                "[转发 · @${item.origAuthorName}] ${v.title}"
            } else {
                v.title
            }
            val parts = mutableListOf<String>()
            if (v.playText.isNotEmpty()) parts.add("播放 ${v.playText}")
            if (v.danmakuText.isNotEmpty()) parts.add("弹幕 ${v.danmakuText}")
            if (v.durationText.isNotEmpty()) parts.add(v.durationText)
            parts.add("点击播放 ›")
            holder.videoMeta.text = parts.joinToString(" · ")
            Glide.with(holder.videoCover.context)
                .load(ImageUrlUtils.normalizeHttps(v.cover))
                .placeholder(R.drawable.video_placeholder_bg)
                .centerCrop()
                .into(holder.videoCover)
            holder.videoBox.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    val cur = items[pos]
                    (cur.video ?: cur.origVideo)?.let { vid -> onPlayVideo(cur, vid) }
                }
            }
            mediaFocusables.add(holder.videoBox)
        } else {
            holder.videoBox.visibility = View.GONE
            holder.videoBox.setOnClickListener(null)
        }

        val allImages = (item.images + item.origImages).distinct()
        holder.imagesRow.removeAllViews()
        if (allImages.isNotEmpty()) {
            holder.imagesRow.visibility = View.VISIBLE
            val thumbW = (130f * dp).toInt()
            val thumbH = (84f * dp).toInt()
            val borderPad = (3f * dp).toInt()
            val innerCorner = 6f * dp
            allImages.take(4).forEachIndexed { picIdx, url ->
                val imgNormalBg = GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    cornerRadius = 9f * dp
                    setStroke((1f * dp).toInt(), Color.parseColor("#33FFFFFF"))
                }
                val imgFocusBg = GradientDrawable().apply {
                    setColor(focusColor)
                    cornerRadius = 9f * dp
                    setStroke((2f * dp).toInt(), focusColor)
                }
                val frame = FrameLayout(holder.imagesRow.context).apply {
                    id = View.generateViewId()
                    isFocusable = true
                    isClickable = true
                    setPadding(borderPad, borderPad, borderPad, borderPad)
                    background = imgNormalBg
                    layoutParams = LinearLayout.LayoutParams(thumbW + borderPad * 2, thumbH + borderPad * 2).apply {
                        marginEnd = (8f * dp).toInt()
                    }
                    setOnFocusChangeListener { view, hasFocus ->
                        view.background = if (hasFocus) imgFocusBg else imgNormalBg
                        val s = if (hasFocus) 1.05f else 1.0f
                        view.animate().scaleX(s).scaleY(s).setDuration(100L).start()
                    }
                    setOnClickListener { onViewImages(allImages, picIdx) }
                }
                val iv = ImageView(holder.imagesRow.context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, o: Outline) {
                            o.setRoundRect(0, 0, view.width, view.height, innerCorner)
                        }
                    }
                    clipToOutline = true
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                }
                Glide.with(iv.context)
                    .load(ImageUrlUtils.normalizeHttps(url))
                    .placeholder(R.drawable.video_placeholder_bg)
                    .override(thumbW, thumbH)
                    .centerCrop()
                    .into(iv)
                frame.addView(iv)
                holder.imagesRow.addView(frame)
                mediaFocusables.add(frame)
            }
            if (allImages.size > 4) {
                holder.imagesRow.addView(TextView(holder.imagesRow.context).apply {
                    text = "+${allImages.size - 4}张"
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#CCFFFFFF"))
                    gravity = Gravity.CENTER
                    setPadding((8f * dp).toInt(), 0, (4f * dp).toInt(), 0)
                })
            }
        } else {
            holder.imagesRow.visibility = View.GONE
        }

        if (mediaFocusables.isNotEmpty()) {
            holder.card.nextFocusRightId = mediaFocusables.first().id
            holder.card.nextFocusLeftId = mediaFocusables.last().id
            mediaFocusables.forEachIndexed { idx, mView ->
                mView.nextFocusLeftId = if (idx == 0) holder.card.id else mediaFocusables[idx - 1].id
                mView.nextFocusRightId = if (idx < mediaFocusables.lastIndex) mediaFocusables[idx + 1].id else holder.card.id
            }
        } else {
            holder.card.nextFocusRightId = holder.card.id
            holder.card.nextFocusLeftId = holder.card.id
        }

        val likeLabel = if (item.isLiked) "👍 ${item.likeCount} (已赞)" else "👍 ${item.likeCount}"
        val mediaHint = when {
            v != null && allImages.isNotEmpty() -> "左右键: 选视频/图"
            v != null -> "左右键: 选视频"
            allImages.isNotEmpty() -> "左右键: 选图"
            else -> ""
        }
        val clickHint = if (item.commentId > 0L) "确定: 评论" else ""
        val longHint = if (item.isLiked) "长按取消赞" else "长按点赞"
        holder.statTv.text = listOf(
            likeLabel,
            "💬 ${item.commentCount}",
            "↗ ${item.forwardCount}",
            clickHint,
            mediaHint,
            longHint
        ).filter { it.isNotEmpty() }.joinToString("   ·   ")
        holder.statTv.setTextColor(if (item.isLiked) accentColor else Color.parseColor("#88AABBCC"))
        holder.card.background = if (holder.card.hasFocus()) holder.focusedBg else holder.normalBg
        holder.card.setOnFocusChangeListener { view, hasFocus ->
            view.background = if (hasFocus) holder.focusedBg else holder.normalBg
        }
        holder.card.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                onOpenComments(items[pos])
            }
        }
        holder.card.setOnLongClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                onLongClickDynamic(items[pos], pos)
            }
            true
        }
    }

    override fun getItemCount(): Int = items.size
}
