package tv.bbll.revive.ui.adapter

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import tv.bbll.revive.util.ThemePalette

/**
 * Stadium pill-shaped list adapter used by [tv.bbll.revive.ui.fragment.SearchFragment]
 * for hot search keywords, search history chips, and live search suggestions.
 */
internal class SearchPillAdapter(
    private var prefix: String,
    private val onClick: (String) -> Unit,
    private val onLongClick: ((String) -> Boolean)? = null
) : RecyclerView.Adapter<SearchPillAdapter.VH>() {

    private val items = mutableListOf<String>()

    fun setPrefix(newPrefix: String) {
        prefix = newPrefix
    }

    fun submitList(newItems: List<String>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val dp = parent.resources.displayMetrics.density
        val normalBg = GradientDrawable().apply {
            setColor(Color.parseColor("#665A5E68"))
            cornerRadius = 999f * dp
        }
        val focusedBg = GradientDrawable().apply {
            setColor(ThemePalette.focusHighlightColor(parent.context))
            cornerRadius = 999f * dp
        }
        val tv = TextView(parent.context).apply {
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding((22f * dp).toInt(), (11f * dp).toInt(), (22f * dp).toInt(), (11f * dp).toInt())
            isFocusable = true
            isClickable = true
            isLongClickable = (onLongClick != null)
            background = normalBg
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.WRAP_CONTENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, (7f * dp).toInt(), 0, (7f * dp).toInt()) }
            setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) focusedBg else normalBg
            }
        }
        return VH(tv)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val raw = items[position]
        holder.tv.text = "$prefix$raw"
        holder.tv.setOnClickListener { onClick(raw) }
        if (onLongClick != null) {
            holder.tv.setOnLongClickListener { onLongClick.invoke(raw) }
        }
    }

    override fun getItemCount(): Int = items.size
}
