package tv.bbll.revive.ui.fragment

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.bumptech.glide.Glide
import tv.bbll.revive.util.ThemePalette

/** Diffuse cover colours behind the text. Never allocate a full-screen blur buffer. */
internal class DetailBackdrop(context: Context) : FrameLayout(context) {
    private val art = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    init {
        ThemePalette.applyPageBackground(this)
        addView(art, LayoutParams(-1, -1))
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#5C0A0D1B"), Color.parseColor("#C9121527"), Color.parseColor("#FF101221")))
        }, LayoutParams(-1, -1))
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.TRANSPARENT, Color.parseColor("#990B0D1A")))
        }, LayoutParams(-1, -1))
    }

    fun load(url: String) {
        if (url.isBlank()) return
        Glide.with(context).asBitmap().load(url).override(36, 20).centerCrop().dontAnimate().into(art)
    }
}
