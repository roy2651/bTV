package tv.bbll.revive.ui.fragment.dynamic

import android.graphics.Color
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import tv.bbll.revive.R
import tv.bbll.revive.ui.fragment.DynamicFragment.UpEntry
import tv.bbll.revive.util.ImageUrlUtils

/**
 * Left-sidebar UP host list adapter for [tv.bbll.revive.ui.fragment.DynamicFragment],
 * with DiffUtil updates, deterministic vertical D-pad focus stepping, and long-press support.
 */
class DynamicUpListAdapter(
    private val recyclerView: RecyclerView,
    private val onNearEnd: () -> Unit,
    private val onLongSelect: (UpEntry) -> Boolean,
    private val onSelect: (UpEntry) -> Unit
) : RecyclerView.Adapter<DynamicUpListAdapter.VH>() {

    private val items = mutableListOf<UpEntry>()
    private var selectedPos = 0
    private var retainedUid: String? = null

    fun removeByUid(uid: String): Int {
        val idx = items.indexOfFirst { it.uid == uid }
        if (idx < 0) return -1
        if (uid == retainedUid) retainedUid = null
        items.removeAt(idx)
        if (selectedPos == idx) {
            selectedPos = 0
            if (items.isNotEmpty()) notifyItemChanged(0)
        } else if (selectedPos > idx) {
            selectedPos--
        }
        notifyItemRemoved(idx)
        return idx
    }

    fun positionForUid(uid: String?): Int =
        if (uid == null) 0 else items.indexOfFirst { it.uid == uid }.coerceAtLeast(0)

    fun setSelectedUid(uid: String?) {
        val old = selectedPos
        val next = positionForUid(uid)
        if (old != next) {
            selectedPos = next
            if (old in items.indices) notifyItemChanged(old)
            if (next in items.indices) notifyItemChanged(next)
        }
    }

    fun submitList(incoming: List<UpEntry>, keepSelectedUid: String? = null, retainMissing: Boolean = false) {
        // A refresh can load just page one while the right side still shows a later UP.
        // Keep that row at the end until its real page supplies the correct position.
        val retained = if (retainMissing && keepSelectedUid != null && incoming.none { it.uid == keepSelectedUid }) {
            items.firstOrNull { it.uid == keepSelectedUid }
        } else null
        retainedUid = retained?.uid
        val newItems = if (retained == null) incoming else incoming + retained
        val oldSelectedPos = selectedPos
        val newSelectedPos = if (keepSelectedUid == null) {
            0
        } else {
            newItems.indexOfFirst { it.uid == keepSelectedUid }.takeIf { it >= 0 } ?: 0
        }
        if (items == newItems) {
            if (oldSelectedPos != newSelectedPos) {
                selectedPos = newSelectedPos
                if (oldSelectedPos in items.indices) notifyItemChanged(oldSelectedPos)
                if (newSelectedPos in items.indices) notifyItemChanged(newSelectedPos)
            }
            return
        }
        val oldItems = ArrayList(items)
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition].uid == newItems[newItemPosition].uid

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition] == newItems[newItemPosition] &&
                    (oldItemPosition == oldSelectedPos) == (newItemPosition == newSelectedPos)
        })
        items.clear()
        items.addAll(newItems)
        selectedPos = newSelectedPos
        diff.dispatchUpdatesTo(this)
    }

    fun appendItems(moreItems: List<UpEntry>) {
        if (moreItems.isEmpty()) return
        if (retainedUid != null) {
            val selected = items.getOrNull(selectedPos)?.uid
            submitList(items.dropLast(1) + moreItems, selected, retainMissing = true)
            return
        }
        val start = items.size
        items.addAll(moreItems)
        notifyItemRangeInserted(start, moreItems.size)
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val clickView: View = view.findViewById(R.id.click_view)
        val indicator: View = view.findViewById(R.id.indicator)
        val avatar: AppCompatImageView = view.findViewById(R.id.image_avatar)
        val name: AppCompatTextView = view.findViewById(R.id.text_name)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.cell_following, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val entry = items[position]
        val isActive = (position == selectedPos)
        holder.name.text = entry.name
        holder.indicator.visibility = if (entry.uid == null) View.VISIBLE else View.INVISIBLE
        holder.clickView.isSelected = isActive
        holder.name.setTextColor(Color.WHITE)

        if (entry.uid == null) {
            holder.avatar.setImageResource(R.drawable.tab_dynamic)
            holder.avatar.setColorFilter(Color.WHITE)
        } else {
            holder.avatar.clearColorFilter()
            val url = ImageUrlUtils.normalizeHttps(entry.avatarUrl)
            if (url.isNotEmpty()) {
                Glide.with(holder.avatar.context)
                    .load(url)
                    .apply(RequestOptions.circleCropTransform())
                    .placeholder(R.mipmap.default_avatar)
                    .error(R.mipmap.default_avatar)
                    .into(holder.avatar)
            } else {
                holder.avatar.setImageResource(R.mipmap.default_avatar)
            }
        }

        holder.clickView.setOnKeyListener { view, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val pos = holder.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val nextPos = pos + 1
                    if (nextPos >= items.size - 10) {
                        onNearEnd()
                    }
                    if (nextPos < items.size) {
                        view.playSoundEffect(SoundEffectConstants.NAVIGATION_DOWN)
                        focusPosition(nextPos)
                    }
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    val prevPos = pos - 1
                    if (prevPos >= 0) {
                        view.playSoundEffect(SoundEffectConstants.NAVIGATION_UP)
                        focusPosition(prevPos)
                    }
                    true
                }
                else -> false
            }
        }

        holder.clickView.setOnClickListener {
            val old = selectedPos
            val now = holder.bindingAdapterPosition
            if (now != RecyclerView.NO_POSITION) {
                selectedPos = now
                notifyItemChanged(old)
                notifyItemChanged(now)
                onSelect(items[now])
            }
        }

        val canLongClick = entry.uid != null
        holder.clickView.isLongClickable = canLongClick
        if (canLongClick) {
            holder.clickView.setOnLongClickListener {
                val now = holder.bindingAdapterPosition
                if (now != RecyclerView.NO_POSITION) onLongSelect(items[now]) else false
            }
        } else {
            holder.clickView.setOnLongClickListener(null)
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
