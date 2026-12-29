package tv.bbll.revive.ui.dialog.profile

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import tv.bbll.revive.R
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.util.ImageUrlUtils

/**
 * TV D-pad friendly adapter for [tv.bbll.revive.ui.dialog.FollowersDialog].
 * Renders avatar, nickname, dynamically fetched LV badge, bio/UID, and follow relation badge.
 */
internal class FollowersAdapter(
    private val recyclerView: RecyclerView,
    private val dp: Float,
    private val focusColor: Int,
    private val activeColor: Int,
    private val onNearEnd: () -> Unit,
    private val onClick: (BiliExtApi.FollowerEntry) -> Unit
) : RecyclerView.Adapter<FollowersAdapter.VH>() {

    private val items = mutableListOf<BiliExtApi.FollowerEntry>()

    fun submit(newItems: List<BiliExtApi.FollowerEntry>, append: Boolean) {
        if (!append) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        } else if (newItems.isNotEmpty()) {
            val existingMids = items.asSequence().map { it.mid }.toHashSet()
            val filtered = newItems.filter { existingMids.add(it.mid) }
            if (filtered.isNotEmpty()) {
                val start = items.size
                items.addAll(filtered)
                notifyItemRangeInserted(start, filtered.size)
            }
        }
    }

    fun updateLevel(mid: Long, level: Int) {
        val idx = items.indexOfFirst { it.mid == mid }
        if (idx >= 0 && items[idx].level != level) {
            items[idx] = items[idx].copy(level = level)
            notifyItemChanged(idx)
        }
    }

    class VH(
        val card: LinearLayout,
        val avatar: ImageView,
        val name: TextView,
        val levelBadge: TextView,
        val subtitle: TextView,
        val badge: TextView,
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
            isFocusableInTouchMode = true
            background = normalBg
            setPadding((14f * dp).toInt(), (10f * dp).toInt(), (14f * dp).toInt(), (10f * dp).toInt())
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (10f * dp).toInt()
            }
        }

        val avatarSz = (48f * dp).toInt()
        val avatarIv = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(avatarSz, avatarSz).apply {
                marginEnd = (14f * dp).toInt()
            }
        }
        card.addView(avatarIv)

        val infoCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val nameRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val nameTv = TextView(ctx).apply {
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val levelTv = TextView(ctx).apply {
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CCFB7299"))
                cornerRadius = 4f * dp
            }
            setPadding((6f * dp).toInt(), (2f * dp).toInt(), (6f * dp).toInt(), (2f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = (8f * dp).toInt()
            }
            visibility = View.GONE
        }
        nameRow.addView(nameTv)
        nameRow.addView(levelTv)
        val subTv = TextView(ctx).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#CCFFFFFF"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        infoCol.addView(nameRow)
        infoCol.addView(subTv)
        card.addView(infoCol)

        val badgeTv = TextView(ctx).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(activeColor)
                cornerRadius = 6f * dp
            }
            setPadding((10f * dp).toInt(), (4f * dp).toInt(), (10f * dp).toInt(), (4f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = (10f * dp).toInt()
            }
            visibility = View.GONE
        }
        card.addView(badgeTv)

        return VH(card, avatarIv, nameTv, levelTv, subTv, badgeTv, normalBg, focusedBg)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val entry = items[position]
        holder.name.text = entry.uname
        if (entry.level >= 0) {
            holder.levelBadge.text = "LV${entry.level}"
            holder.levelBadge.visibility = View.VISIBLE
        } else {
            holder.levelBadge.visibility = View.GONE
        }
        holder.subtitle.text = entry.sign.ifEmpty { "UID ${entry.mid}" }

        when {
            entry.isMutualFollow -> {
                holder.badge.text = "互相关注"
                holder.badge.visibility = View.VISIBLE
            }
            entry.isFollowing -> {
                holder.badge.text = "已关注"
                holder.badge.visibility = View.VISIBLE
            }
            else -> {
                holder.badge.visibility = View.GONE
            }
        }

        val avatarUrl = ImageUrlUtils.normalizeHttps(entry.face)
        if (avatarUrl.isNotEmpty()) {
            Glide.with(holder.avatar.context)
                .load(avatarUrl)
                .apply(RequestOptions.circleCropTransform())
                .placeholder(R.mipmap.default_avatar)
                .error(R.mipmap.default_avatar)
                .into(holder.avatar)
        } else {
            holder.avatar.setImageResource(R.mipmap.default_avatar)
        }

        holder.card.background = if (holder.card.hasFocus()) holder.focusedBg else holder.normalBg
        holder.card.setOnFocusChangeListener { v, hasFocus ->
            v.background = if (hasFocus) holder.focusedBg else holder.normalBg
            if (hasFocus) {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos >= items.size - 5) {
                    onNearEnd()
                }
            }
        }

        holder.card.setOnKeyListener { view, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val pos = holder.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val nextPos = pos + 1
                    if (nextPos < items.size) {
                        view.playSoundEffect(SoundEffectConstants.NAVIGATION_DOWN)
                        focusPosition(nextPos)
                        if (nextPos >= items.size - 5) onNearEnd()
                        true
                    } else {
                        // Allow D-pad DOWN from the last item to move focus to footer Close button
                        false
                    }
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    val prevPos = pos - 1
                    if (prevPos >= 0) {
                        view.playSoundEffect(SoundEffectConstants.NAVIGATION_UP)
                        focusPosition(prevPos)
                        true
                    } else {
                        true
                    }
                }
                else -> false
            }
        }

        holder.card.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                onClick(items[pos])
            }
        }
    }

    private fun focusPosition(targetPos: Int) {
        val vh = recyclerView.findViewHolderForAdapterPosition(targetPos)
        if (vh != null) {
            vh.itemView.requestFocus()
            recyclerView.scrollToPosition(targetPos)
        } else {
            recyclerView.scrollToPosition(targetPos)
            recyclerView.post {
                recyclerView.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
            }
        }
    }

    override fun getItemCount(): Int = items.size
}
