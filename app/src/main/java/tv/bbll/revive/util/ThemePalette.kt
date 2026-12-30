package tv.bbll.revive.util

import android.content.Context
import android.graphics.Color
import android.view.View
import tv.bbll.revive.R
import tv.bbll.revive.data.prefs.AppPreferences

/**
 * Shared colors for the default night theme and the three legacy themes.
 */
object ThemePalette {

    const val GRAY_BG_HEX = "#FF313131"

    fun currentTheme(context: Context): String =
        AppPreferences(context).appTheme

    fun isDarkTheme(context: Context): Boolean =
        currentTheme(context) == "黑色"

    fun isGrayTheme(context: Context): Boolean =
        currentTheme(context) == "灰色"

    /** Unified high-saturation purple focus highlight across all themes so TV remote focus always stands out. */
    fun focusHighlightColor(context: Context): Int =
        androidx.core.content.ContextCompat.getColor(context, R.color.tv_focus_fill)

    /** Translucent purple overlay used for focused thumbnail borders/backdrops. */
    fun focusTintOverlayColor(@Suppress("UNUSED_PARAMETER") context: Context): Int =
        Color.parseColor("#446040CC")

    /** Theme-matched active/primary button & badge fill (`?tabBarHighlight` / `?fourthBackgroundColor`). */
    fun activeHighlightColor(context: Context): Int = when (currentTheme(context)) {
        "黑色" -> Color.parseColor("#FF383D4A")
        "灰色" -> Color.parseColor("#FF4A4A4A")
        "粉红" -> Color.parseColor("#66D87A96")
        else -> androidx.core.content.ContextCompat.getColor(context, R.color.fourthBackgroundColor)
    }

    /** High-contrast accent text color readable on dark dialog/overlay backgrounds (`?colorAccent`). */
    fun accentTextColor(context: Context): Int = when (currentTheme(context)) {
        "黑色" -> Color.parseColor("#FFE0E4EC")
        "灰色" -> Color.parseColor("#FFE6E6E6")
        "粉红" -> Color.parseColor("#FFFB7299")
        else -> androidx.core.content.ContextCompat.getColor(context, R.color.colorAccent)
    }

    /** Indeterminate ProgressBar / refresh spinner tint matching the active theme. */
    fun spinnerTintColor(context: Context): Int = accentTextColor(context)

    /** Video / poster cover placeholder drawable matching the active theme. */
    fun videoPlaceholderRes(context: Context): Int = when (currentTheme(context)) {
        "黑色", "灰色" -> R.drawable.video_placeholder_bg_dark
        else -> R.drawable.video_placeholder_bg
    }

    /** Applies the standard fullscreen overlay background matching the active theme. */
    fun applyPageBackground(view: View) {
        when (currentTheme(view.context)) {
            "黑色" -> view.setBackgroundColor(Color.BLACK)
            "灰色" -> view.setBackgroundColor(Color.parseColor(GRAY_BG_HEX))
            "粉红" -> view.setBackgroundResource(R.mipmap.background_image)
            else -> view.setBackgroundResource(R.drawable.tv_night)
        }
    }

    // Shared semantic surface / text tokens for programmatic TV dialogs & cards
    val surfacePanelColor: Int get() = Color.parseColor("#FC1A1D2E")
    val surfacePanelDarkColor: Int get() = Color.parseColor("#FC131624")
    val surfaceCardColor: Int get() = Color.parseColor("#FF292D40")
    val surfaceCardFocusedColor: Int get() = Color.parseColor("#33FFFFFF")
    val surfaceSubBoxColor: Int get() = Color.parseColor("#55000000")
    val surfaceChipColor: Int get() = Color.parseColor("#2AFFFFFF")
    val surfaceChipDisabledColor: Int get() = Color.parseColor("#14FFFFFF")
    val surfaceButtonMutedColor: Int get() = Color.parseColor("#22FFFFFF")
    val surfaceStatusBarColor: Int get() = Color.parseColor("#FF24283B")
    val surfaceLogBgColor: Int get() = Color.parseColor("#FF0F1117")
    val borderSubtleColor: Int get() = Color.parseColor("#33FFFFFF")
    val borderMediumColor: Int get() = Color.parseColor("#44FFFFFF")
    val dividerSubtleColor: Int get() = Color.parseColor("#22FFFFFF")
    val textBodyColor: Int get() = Color.parseColor("#F2FFFFFF")
    val textSecondaryColor: Int get() = Color.parseColor("#FFD0D5E6")
    val textMutedColor: Int get() = Color.parseColor("#FFB1B8CC")
    val textHintColor: Int get() = Color.parseColor("#FFB8C0D4")
    val textEmptyColor: Int get() = Color.parseColor("#AAB2C0")
    val dangerNormalColor: Int get() = Color.parseColor("#44E53935")
    val dangerFocusColor: Int get() = Color.parseColor("#FFE53935")

    /** Creates a rounded [android.graphics.drawable.GradientDrawable] with optional stroke. */
    fun roundedDrawable(
        fillColor: Int,
        cornerRadiusPx: Float,
        strokeWidthPx: Int = 0,
        strokeColor: Int = Color.TRANSPARENT
    ): android.graphics.drawable.GradientDrawable = android.graphics.drawable.GradientDrawable().apply {
        setColor(fillColor)
        cornerRadius = cornerRadiusPx
        if (strokeWidthPx > 0 && strokeColor != Color.TRANSPARENT) {
            setStroke(strokeWidthPx, strokeColor)
        }
    }

    /** Binds a pair of normal/focused backgrounds to [view], keeping initial state in sync. */
    fun bindFocusBackground(
        view: View,
        normal: android.graphics.drawable.Drawable,
        focused: android.graphics.drawable.Drawable,
        onFocusChanged: ((Boolean) -> Unit)? = null
    ) {
        view.background = if (view.hasFocus()) focused else normal
        view.setOnFocusChangeListener { v, hasFocus ->
            v.background = if (hasFocus) focused else normal
            onFocusChanged?.invoke(hasFocus)
        }
    }
}
