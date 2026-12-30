package tv.bbll.revive.ui.view

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import tv.bbll.revive.R

class TabBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    enum class Tab {
        SEARCH, HOME, CATEGORY, DYNAMIC, LIVE, ME, AVATAR, SETTING
    }

    var onTabPreview: ((Tab) -> Unit)? = null
    private val preview = Runnable {
        if (hasWindowFocus() && isShown) focusedTab?.let { onTabPreview?.invoke(it) }
    }
    val focusedTab: Tab? get() = tabButtons.entries.firstOrNull { it.value.isFocused }?.key

    fun cancelPreview() = removeCallbacks(preview)

    override fun onDetachedFromWindow() {
        cancelPreview()
        super.onDetachedFromWindow()
    }

    var onTabSelected: ((Tab) -> Unit)? = null

    private val imageAvatar: AppCompatImageView
    private val tabButtons: Map<Tab, View>

    init {
        LayoutInflater.from(context).inflate(R.layout.view_tab_bar, this, true)
        imageAvatar = findViewById(R.id.rail_avatar)
        tabButtons = mapOf(
            Tab.SEARCH to findViewById(R.id.button_search),
            Tab.HOME to findViewById(R.id.button_home),
            Tab.CATEGORY to findViewById(R.id.button_category),
            Tab.DYNAMIC to findViewById(R.id.button_dynamic),
            Tab.LIVE to findViewById(R.id.button_live),
            Tab.ME to findViewById(R.id.button_me),
            Tab.AVATAR to findViewById(R.id.rail_account),
            Tab.SETTING to findViewById(R.id.button_setting)
        )

        tabButtons.forEach { (tab, view) ->
            view.setOnFocusChangeListener { _, focused ->
                cancelPreview()
                if (focused && tab != Tab.AVATAR) postDelayed(preview, 300L)
            }
            view.setOnClickListener {
                cancelPreview()
                selectTab(tab)
                onTabSelected?.invoke(tab)
            }
        }
    }

    fun focusTab(tab: Tab) {
        tabButtons[tab]?.requestFocus()
    }

    fun selectTab(tab: Tab) {
        tabButtons.forEach { (t, view) ->
            view.isSelected = (t == tab)
        }
    }

    fun updateAvatar(url: String?) {
        val normalized = tv.bbll.revive.util.ImageUrlUtils.normalizeHttps(url)
        if (normalized.isNotEmpty()) {
            Glide.with(context)
                .load(normalized)
                .apply(RequestOptions.circleCropTransform())
                .placeholder(R.mipmap.default_avatar)
                .error(R.mipmap.default_avatar)
                .into(imageAvatar)
        } else {
            Glide.with(context).clear(imageAvatar)
            imageAvatar.setImageResource(R.mipmap.default_avatar)
        }
    }
}
