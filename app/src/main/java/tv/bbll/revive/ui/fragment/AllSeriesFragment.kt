package tv.bbll.revive.ui.fragment

import android.animation.ObjectAnimator
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import tv.bbll.revive.R
import tv.bbll.revive.model.lane.LaneItemModel
import tv.bbll.revive.model.series.AllSeriesFilterModel
import tv.bbll.revive.model.series.SeriesTypeEnum
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.GetAllSeriesWrapper
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.ui.view.RefreshSpinnerOverlay
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.ThemePalette
import org.koin.android.ext.android.inject

/**
 * Full-screen 6-column poster browser with right-side collapsible filter rail
 * for 番剧 / 国创 / 电影 / 电视剧 / 纪录片 / 综艺, faithful to original BBLL.
 */
class AllSeriesFragment : Fragment() {

    private val networkManager: NetworkManager by inject()

    private lateinit var recyclerView: RecyclerView
    private lateinit var filterRecyclerView: RecyclerView
    private lateinit var filterPanel: FrameLayout
    private lateinit var titleText: AppCompatTextView
    private lateinit var viewInfo: View
    private lateinit var imageInfo: AppCompatImageView
    private lateinit var textInfo: AppCompatTextView

    private lateinit var gridAdapter: SeriesGridAdapter
    private lateinit var filterAdapter: FilterRailAdapter

    private var seasonType: Int = SeriesTypeEnum.Anime.type
    private var filterSlideOffset: Int = -215
    private var isFilterExpanded: Boolean = false
    private var currentPage: Int = 1
    private var hasMore: Boolean = true
    private var isLoading: Boolean = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val wrapper = FrameLayout(requireContext()).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            isClickable = true
            isFocusable = false
            ThemePalette.applyPageBackground(this)
        }
        inflater.inflate(R.layout.fragment_all_series, wrapper, true)
        return wrapper
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        seasonType = arguments?.getInt(ARG_SEASON_TYPE, SeriesTypeEnum.Anime.type) ?: SeriesTypeEnum.Anime.type

        val backBtn = view.findViewById<AppCompatImageView>(R.id.button_back_1)
        backBtn.setOnClickListener {
            parentFragmentManager.popBackStack()
        }

        titleText = view.findViewById(R.id.text_top_title)
        viewInfo = view.findViewById(R.id.view_info)
        imageInfo = view.findViewById(R.id.image_info)
        textInfo = view.findViewById(R.id.text_info)
        filterPanel = view.findViewById(R.id.viewFilter)
        recyclerView = view.findViewById(R.id.recyclerView)
        filterRecyclerView = view.findViewById(R.id.recyclerViewFilter)

        val enumType = SeriesTypeEnum.values().firstOrNull { it.type == seasonType } ?: SeriesTypeEnum.Anime
        titleText.text = enumType.showName

        // 6-column poster grid
        val glm = GridLayoutManager(requireContext(), 6)
        recyclerView.layoutManager = glm
        recyclerView.setItemViewCacheSize(18)
        (recyclerView as? tv.bbll.revive.ui.view.GridFocusRecyclerView)?.apply {
            onRequestLoadMore = {
                if (!isLoading && hasMore) {
                    currentPage++
                    loadSeries(reset = false)
                }
            }
            onRightEdgeFocusSearch = {
                filterRecyclerView.getChildAt(0) ?: filterRecyclerView
            }
        }
        gridAdapter = SeriesGridAdapter(
            onItemClick = { item -> openSeriesItem(item) },
            onItemFocused = { setFilterExpanded(false) }
        )
        recyclerView.adapter = gridAdapter

        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !isLoading && hasMore) {
                    val last = glm.findLastVisibleItemPosition()
                    if (last >= gridAdapter.itemCount - 12) {
                        currentPage++
                        loadSeries(reset = false)
                    }
                }
            }
        })

        // Right-side collapsible filter rail
        filterSlideOffset = -resources.getDimensionPixelSize(R.dimen.px215)
        (filterPanel.layoutParams as? ConstraintLayout.LayoutParams)?.let { lp ->
            lp.marginEnd = filterSlideOffset
            filterPanel.layoutParams = lp
        }
        filterPanel.setBackgroundColor(
            when (ThemePalette.currentTheme(requireContext())) {
                "黑色" -> Color.parseColor("#E6181818")
                "灰色" -> Color.parseColor("#E62A2A2A")
                else -> Color.parseColor("#E6262430")
            }
        )

        filterRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        filterAdapter = FilterRailAdapter(
            filters = buildFiltersForType(seasonType),
            onFilterFocused = { hasFocus ->
                if (hasFocus) setFilterExpanded(true)
            },
            onFilterClicked = { pos -> showFilterDialog(pos) }
        )
        filterRecyclerView.adapter = filterAdapter

        RefreshSpinnerOverlay.show(view)
        loadSeries(reset = true)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        RefreshSpinnerOverlay.hide(view)
    }

    private fun setFilterExpanded(expand: Boolean) {
        if (expand == isFilterExpanded) return
        isFilterExpanded = expand
        val targetX = if (expand) filterSlideOffset.toFloat() else 0f
        ObjectAnimator.ofFloat(filterPanel, "translationX", targetX).apply {
            duration = 260L
            start()
        }
    }

    private fun showFilterDialog(position: Int) {
        if (!isFilterExpanded) setFilterExpanded(true)
        val filter = filterAdapter.getFilter(position) ?: return
        val options = filter.options ?: return
        val labels = options.map { it.title }

        TvDialogs.showOptionList(
            context = requireContext(),
            title = filter.title.orEmpty(),
            options = labels,
            currentIndex = filter.currentSelect
        ) { which ->
            if (filter.currentSelect != which) {
                filter.currentSelect = which
                filterAdapter.notifyItemChanged(position)
                currentPage = 1
                hasMore = true
                RefreshSpinnerOverlay.show(view)
                loadSeries(reset = true)
            }
        }
    }

    private fun loadSeries(reset: Boolean) {
        isLoading = true
        if (reset) {
            currentPage = 1
            hasMore = true
        }
        networkManager.getAllSeries(
            currentPage,
            seasonType,
            filterAdapter.allFilters(),
            object : NetResultCallback<BaseResponse<GetAllSeriesWrapper>> {
                override fun onResponse(response: BaseResponse<GetAllSeriesWrapper>?) {
                    isLoading = false
                    if (!isAdded) return
                    RefreshSpinnerOverlay.hide(view)
                    val list = response?.data?.list.orEmpty()
                    if (list.isNotEmpty()) {
                        viewInfo.visibility = View.GONE
                        if (reset) {
                            gridAdapter.replaceAll(list)
                            recyclerView.scrollToPosition(0)
                            recyclerView.post {
                                if (isAdded && !isFilterExpanded) {
                                    recyclerView.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                                }
                            }
                        } else {
                            gridAdapter.appendAll(list)
                        }
                        if (list.size < 24) {
                            hasMore = false
                        }
                    } else if (reset) {
                        gridAdapter.replaceAll(emptyList())
                        viewInfo.visibility = View.VISIBLE
                        imageInfo.setImageResource(R.mipmap.empty)
                        textInfo.setText(R.string.empty_data)
                        hasMore = false
                    } else {
                        hasMore = false
                    }
                }

                override fun onFailure(th: Throwable?) {
                    isLoading = false
                    if (!isAdded) return
                    RefreshSpinnerOverlay.hide(view)
                    if (reset) {
                        viewInfo.visibility = View.VISIBLE
                        imageInfo.setImageResource(R.mipmap.net_error)
                        textInfo.text = th?.message ?: getString(R.string.net_error)
                    } else {
                        Toast.makeText(requireContext(), "加载失败: ${th?.message ?: "网络异常"}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }

    private fun openSeriesItem(item: LaneItemModel) {
        PgcEpisodeLauncher.openSeasonOrAid(
            fragment = this,
            networkManager = networkManager,
            seasonId = item.season_id,
            fallbackAid = item.oid,
            title = item.title.orEmpty()
        )
    }

    private fun buildFiltersForType(type: Int): List<AllSeriesFilterModel> =
        SeriesFilterCatalog.buildFiltersForType(type, ::getString)

    private class FilterRailAdapter(
        private val filters: List<AllSeriesFilterModel>,
        private val onFilterFocused: (Boolean) -> Unit,
        private val onFilterClicked: (Int) -> Unit
    ) : RecyclerView.Adapter<FilterRailAdapter.VH>() {

        fun allFilters(): List<AllSeriesFilterModel> = filters
        fun getFilter(pos: Int): AllSeriesFilterModel? = filters.getOrNull(pos)

        class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val clickView: View = itemView.findViewById(R.id.click_view)
            val icon: AppCompatImageView = itemView.findViewById(R.id.image_icon)
            val label: AppCompatTextView = itemView.findViewById(R.id.text_filter)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.cell_series_filter, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = filters[position]
            holder.icon.setImageResource(item.iconResourceId)
            val options = item.options
            val selectedIdx = item.currentSelect
            val isFiltered = options != null && selectedIdx > 0 && selectedIdx < options.size
            val text = if (options != null && selectedIdx in options.indices) {
                options[selectedIdx].title
            } else {
                item.title
            }
            holder.label.text = text

            val accentColor = Color.parseColor("#FFB388FF")
            val normalColor = Color.WHITE
            val tint = if (isFiltered) accentColor else normalColor
            holder.icon.setColorFilter(tint)
            holder.label.setTextColor(tint)

            holder.clickView.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    v.setBackgroundColor(Color.parseColor("#886750A4"))
                    onFilterFocused(true)
                } else {
                    v.setBackgroundColor(Color.TRANSPARENT)
                }
            }
            holder.clickView.setOnClickListener { onFilterClicked(position) }
        }

        override fun getItemCount(): Int = filters.size
    }

    private class SeriesGridAdapter(
        private val onItemClick: (LaneItemModel) -> Unit,
        private val onItemFocused: () -> Unit
    ) : RecyclerView.Adapter<SeriesGridAdapter.VH>() {

        private val items = mutableListOf<LaneItemModel>()

        fun replaceAll(list: List<LaneItemModel>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        fun appendAll(list: List<LaneItemModel>) {
            if (list.isEmpty()) return
            val start = items.size
            items.addAll(list)
            notifyItemRangeInserted(start, list.size)
        }

        class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val clickView: View = itemView.findViewById(R.id.click_view)
            val image: AppCompatImageView = itemView.findViewById(R.id.imageView)
            val badge: AppCompatTextView = itemView.findViewById(R.id.text_badge)
            val title: AppCompatTextView = itemView.findViewById(R.id.textView)
            val sub: AppCompatTextView = itemView.findViewById(R.id.text_sub)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.cell_series, parent, false)
            // Let GridLayoutManager divide width evenly across 6 columns
            v.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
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
            holder.title.text = item.title.orEmpty()
            holder.title.setTextColor(Color.WHITE)
            holder.sub.text = item.subTitle.orEmpty()
                .ifEmpty { item.desc.orEmpty() }
                .ifEmpty { item.new_ep?.index_show.orEmpty() }
            holder.sub.setTextColor(Color.parseColor("#B8FFFFFF"))

            val badgeText = item.badge_info?.text.orEmpty()
            val badgeColorHex = item.badge_info?.bg_color.orEmpty()
            if (badgeText.isNotEmpty()) {
                holder.badge.visibility = View.VISIBLE
                holder.badge.text = badgeText
                holder.badge.setTextColor(Color.WHITE)
                val bgColor = runCatching {
                    if (badgeColorHex.startsWith("#")) Color.parseColor(badgeColorHex)
                    else throw IllegalArgumentException()
                }.getOrElse {
                    when {
                        badgeText.contains("会员") -> Color.parseColor("#FFFB7299")
                        badgeText.contains("独家") || badgeText.contains("出品") -> Color.parseColor("#FF00A1D6")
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

            val placeholderRes = tv.bbll.revive.util.ThemePalette.videoPlaceholderRes(holder.image.context)
            holder.image.setBackgroundResource(placeholderRes)
            val thumb = ImageUrlUtils.posterThumb(holder.image.context, item.cover)
            Glide.with(holder.image.context)
                .load(thumb.url)
                .override(thumb.width, thumb.height)
                .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                .placeholder(placeholderRes)
                .error(placeholderRes)
                .centerCrop()
                .dontAnimate()
                .into(holder.image)

            holder.clickView.setOnClickListener { onItemClick(item) }
            holder.clickView.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) onItemFocused()
                val scale = if (hasFocus) 1.05f else 1.0f
                v.animate().scaleX(scale).scaleY(scale).setDuration(90L).withLayer().start()
            }
        }

        override fun getItemCount(): Int = items.size
    }

    companion object {
        private const val ARG_SEASON_TYPE = "season_type"

        fun newInstance(seasonType: Int): AllSeriesFragment = AllSeriesFragment().apply {
            arguments = Bundle().apply { putInt(ARG_SEASON_TYPE, seasonType) }
        }
    }
}
