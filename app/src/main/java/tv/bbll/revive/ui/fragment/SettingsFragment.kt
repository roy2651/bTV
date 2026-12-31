package tv.bbll.revive.ui.fragment

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.wifi.WifiManager
import android.os.Bundle
import android.text.format.Formatter
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatTextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import tv.bbll.revive.R
import tv.bbll.revive.cast.CastManager
import tv.bbll.revive.cast.ui.CastDebugDialog
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.util.DeviceCapabilityDetector
import tv.bbll.revive.util.FormatUtils
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.dp
import tv.bbll.revive.util.dpF
import java.io.File

class SettingsFragment : Fragment() {

    private val updater = tv.bbll.revive.update.AppUpdater()
    private val networkManager: NetworkManager by inject()
    private val appPrefs: AppPreferences by inject()
    private val castManager: CastManager by inject()

    data class SettingRow(val title: String, var value: String, val onClick: ((Int) -> Unit)? = null)

    private lateinit var recyclerView: RecyclerView
    private lateinit var aboutContainer: View
    private var currentSection = SettingSection.COMMON
    private val currentRows = mutableListOf<SettingRow>()
    private lateinit var adapter: SettingAdapter
    private lateinit var sectionBuilder: SettingsSectionBuilder
    private var cachedCacheSizeText: String = "计算中..."
    private var cachedDeviceCap: DeviceCapabilityDetector.DeviceReport? = null
    private var cachedLanIp: String? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        recyclerView = view.findViewById(R.id.recyclerViewSetting)
        aboutContainer = view.findViewById(R.id.container_about)
        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        (recyclerView as? tv.bbll.revive.ui.view.GridFocusRecyclerView)?.apply {
            setItemViewCacheSize(16)
            enableLinearVerticalNavigation = true
            trapTopEdge = true
        }
        adapter = SettingAdapter(currentRows)
        recyclerView.adapter = adapter

        sectionBuilder = SettingsSectionBuilder(
            appPrefs = appPrefs,
            networkManager = networkManager,
            castManager = castManager,
            host = object : SettingsSectionBuilder.Host {
                override fun requireHostContext(): Context = requireContext()
                override fun screenResolutionPrefix(): String {
                    val dm = resources.displayMetrics
                    return "${dm.widthPixels}x${dm.heightPixels}"
                }
                override fun cachedCacheSizeText(): String = cachedCacheSizeText
                override fun cachedDeviceCap(): DeviceCapabilityDetector.DeviceReport? = cachedDeviceCap
                override fun cachedLanIp(): String? = cachedLanIp
                override fun refreshRow(pos: Int) = this@SettingsFragment.refreshRow(pos)
                override fun reloadSection(section: SettingSection) {
                    if (isAdded && currentSection == section) showSection(section)
                }
                override fun showOptionDialog(
                    title: String,
                    options: List<String>,
                    currentIndex: Int,
                    onSelected: (Int) -> Unit
                ) = this@SettingsFragment.showOptionDialog(title, options, currentIndex, onSelected)

                override fun showBooleanOptionDialog(
                    title: String,
                    currentValue: Boolean,
                    rowPos: Int,
                    onSave: (Boolean) -> Unit
                ) = this@SettingsFragment.showBooleanOptionDialog(title, currentValue, rowPos, onSave)

                override fun clearCacheAsync(rowPos: Int) = this@SettingsFragment.clearCacheAsync(rowPos)
                override fun checkVersion() {
                    updater.checkForUpdate(requireContext(), viewLifecycleOwner.lifecycleScope) {
                        isResumed && isVisible && currentSection == SettingSection.COMMON
                    }
                }
                override fun onThemeChanged() { (activity as? MainActivity)?.applyTheme() }
                override fun onFullScreenChanged() { (activity as? MainActivity)?.applyFullScreenMode() }
                override fun showCastNameDialog(rowPos: Int) = this@SettingsFragment.showCastNameDialog(rowPos)
                override fun showCastDebugDialog() = this@SettingsFragment.showCastDebugDialog()
                override fun showHardwareDetailDialog(title: String, detailText: String) {
                    TvDialogs.showScrollableText(requireContext(), title, detailText)
                }
            }
        )

        val sectionButtons = listOf(
            SettingSection.COMMON to view.findViewById<View>(R.id.button_setting_common),
            SettingSection.PLAY to view.findViewById<View>(R.id.button_setting_play),
            SettingSection.DANMAKU to view.findViewById<View>(R.id.button_setting_dm),
            SettingSection.CAST to view.findViewById<View>(R.id.button_setting_cast),
            SettingSection.LOG to view.findViewById<View>(R.id.button_setting_log),
            SettingSection.ABOUT to view.findViewById<View>(R.id.button_setting_about),
            SettingSection.DEVICE to view.findViewById<View>(R.id.button_setting_device)
        )
        sectionButtons.forEach { (section, btn) ->
            btn.setOnClickListener {
                sectionButtons.forEach { (s, b) -> b.isSelected = (s == section) }
                showSection(section)
            }
        }
        sectionButtons.first().second.isSelected = true
        showSection(SettingSection.COMMON)
        loadCacheSizeAsync()
    }

    private fun loadCacheSizeAsync() {
        val cacheDir = context?.cacheDir ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val bytes = withContext(Dispatchers.IO) { dirSize(cacheDir) }
            if (!isAdded) return@launch
            cachedCacheSizeText = FormatUtils.formatByteSize(bytes)
            if (currentSection == SettingSection.COMMON && currentRows.isNotEmpty()) {
                currentRows[0].value = cachedCacheSizeText
                adapter.notifyItemChanged(0)
            }
        }
    }

    private fun clearCacheAsync(rowPos: Int) {
        val ctx = context ?: return
        val dir = ctx.cacheDir
        viewLifecycleOwner.lifecycleScope.launch {
            withContext(Dispatchers.IO) { deleteChildren(dir) }
            if (!isAdded) return@launch
            cachedCacheSizeText = FormatUtils.formatByteSize(0L)
            Toast.makeText(ctx, "缓存已清理", Toast.LENGTH_SHORT).show()
            refreshRow(rowPos)
        }
    }

    private fun loadDeviceInfoAsync() {
        val appCtx = context?.applicationContext ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val (cap, ip) = withContext(Dispatchers.IO) {
                val detected = cachedDeviceCap ?: DeviceCapabilityDetector.detect(appCtx)
                val ipStr = runCatching {
                    val lanIp = castManager.resolveLanIpv4()
                    if (lanIp.isNotEmpty()) {
                        lanIp
                    } else {
                        val wm = appCtx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                        @Suppress("DEPRECATION")
                        val ipInt = wm?.connectionInfo?.ipAddress ?: 0
                        @Suppress("DEPRECATION")
                        if (ipInt != 0) Formatter.formatIpAddress(ipInt) else "已连接"
                    }
                }.getOrDefault("已连接")
                detected to ipStr
            }
            if (!isAdded) return@launch
            cachedDeviceCap = cap
            cachedLanIp = ip
            if (currentSection == SettingSection.DEVICE) {
                showSection(SettingSection.DEVICE)
            }
        }
    }

    private fun showSection(section: SettingSection) {
        currentSection = section
        if (section == SettingSection.ABOUT) {
            recyclerView.visibility = View.GONE
            aboutContainer.visibility = View.VISIBLE
            return
        }
        aboutContainer.visibility = View.GONE
        recyclerView.visibility = View.VISIBLE

        currentRows.clear()
        currentRows.addAll(sectionBuilder.buildRows(section))
        (recyclerView as? tv.bbll.revive.ui.view.GridFocusRecyclerView)?.lastAdapterPos = 0
        adapter.notifyDataSetChanged()
        if (section == SettingSection.COMMON) loadCacheSizeAsync()
        if (section == SettingSection.DEVICE && (cachedDeviceCap == null || cachedLanIp == null)) {
            loadDeviceInfoAsync()
        }
    }

    private fun refreshRow(pos: Int) {
        val updated = sectionBuilder.buildRows(currentSection)
        if (pos in updated.indices && pos in currentRows.indices) {
            currentRows[pos] = updated[pos]
            adapter.notifyItemChanged(pos)
        }
    }

    private fun showOptionDialog(
        title: String,
        options: List<String>,
        currentIndex: Int,
        onSelected: (Int) -> Unit
    ) {
        TvDialogs.showOptionList(requireContext(), title, options, currentIndex, onSelected = onSelected)
    }

    private fun showBooleanOptionDialog(
        title: String,
        currentValue: Boolean,
        rowPos: Int,
        onSave: (Boolean) -> Unit
    ) {
        showOptionDialog(title, listOf("开", "关"), if (currentValue) 0 else 1) { idx ->
            onSave(idx == 0)
            refreshRow(rowPos)
        }
    }

    private fun showCastNameDialog(rowPos: Int) {
        val ctx = requireContext()
        val dialog = TvDialogs.createDialog(ctx)
        val container = TvDialogs.createPanel(
            context = ctx,
            cornerRadiusDp = 12f,
            bgColor = Color.parseColor("#F22A2D36"),
            strokeColor = ThemePalette.borderSubtleColor,
            strokeWidthDp = 1f,
            padHDp = 24f,
            padVDp = 20f
        )

        container.addView(TextView(ctx).apply {
            text = "投屏设备名称"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, ctx.dp(12f))
        })

        val input = EditText(ctx).apply {
            setText(castManager.getDeviceName())
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#88FFFFFF"))
            hint = "例如: bTV 客厅"
            textSize = 17f
            setSingleLine(true)
            setPadding(ctx.dp(14f), ctx.dp(10f), ctx.dp(14f), ctx.dp(10f))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF1B1E26"))
                cornerRadius = ctx.dpF(8f)
                setStroke(ctx.dp(1f), ThemePalette.borderMediumColor)
            }
        }
        container.addView(input)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, ctx.dp(16f), 0, 0)
        }

        val cancelBtn = TvDialogs.makeActionButton(
            context = ctx,
            label = "取消",
            normalColor = Color.parseColor("#FF3C4152"),
            padHDp = 18f
        ) { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = ctx.dp(12f) }
        }
        val saveBtn = TvDialogs.makeActionButton(
            context = ctx,
            label = "保存",
            normalColor = ThemePalette.activeHighlightColor(ctx),
            padHDp = 18f
        ) {
            val newName = input.text?.toString()?.trim().orEmpty()
            castManager.setDeviceName(newName)
            refreshRow(rowPos)
            dialog.dismiss()
        }
        btnRow.addView(cancelBtn)
        btnRow.addView(saveBtn)
        container.addView(btnRow)

        TvDialogs.showWithWidthRatio(dialog, container, widthRatio = 0.48f, minWidthDp = 460f)
    }

    private fun showCastDebugDialog() {
        CastDebugDialog.show(requireContext(), castManager) {
            showSection(currentSection)
        }
    }

    private fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total
    }

    private fun deleteChildren(dir: File?) {
        dir?.listFiles()?.forEach { it.deleteRecursively() }
    }

    private class SettingAdapter(private val rows: List<SettingRow>) : RecyclerView.Adapter<SettingAdapter.VH>() {
        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val clickView: View = view.findViewById(R.id.click_view)
            val title: AppCompatTextView = view.findViewById(R.id.text_title)
            val sub: AppCompatTextView = view.findViewById(R.id.text_sub)
            val arrow: View = view.findViewById(R.id.image_arrow)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.cell_setting, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val row = rows[position]
            holder.title.text = row.title
            holder.sub.text = row.value
            val action = row.onClick
            holder.arrow.visibility = if (action != null) View.VISIBLE else View.GONE
            if (action != null) {
                holder.clickView.setOnClickListener {
                    val pos = holder.bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        action(pos)
                    }
                }
            } else {
                holder.clickView.setOnClickListener(null)
            }
        }

        override fun getItemCount(): Int = rows.size
    }
}
