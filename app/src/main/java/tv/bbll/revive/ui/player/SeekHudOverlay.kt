package tv.bbll.revive.ui.player

import tv.bbll.revive.util.FormatUtils

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.SeekSheet

/**
 * Half-screen curved-arc seek feedback overlay with expanding ripple and staggered 3-chevron wave.
 */
class SeekHudOverlay(private val rootContainer: ViewGroup, private val scope: CoroutineScope, private val api: BiliExtApi) {
    private val preview = ImageView(rootContainer.context).apply { visibility = View.GONE }
    private var sheet: SeekSheet? = null
    private var pending: Job? = null
    private var boundCid = 0L
    private var expected = -1L
    private var page = -1
    private var bitmap: Bitmap? = null
    private var request: CustomTarget<Bitmap>? = null
    private val images = Glide.with(rootContainer.context.applicationContext)

    fun bind(aid: Long, cid: Long) {
        if (boundCid == cid && pending != null) return
        release()
        if (aid <= 0 || cid <= 0) return
        boundCid = cid
        pending = scope.launch {
            // Let the media connections start before loading the optional preview index.
            kotlinx.coroutines.delay(1_500)
            val result = api.seekSheet(aid, cid)
            if (boundCid == cid) {
                sheet = result
                if (expected >= 0) drawFrame()
            }
        }
    }

    private fun clearPage() {
        preview.setImageDrawable(null)
        preview.visibility = View.GONE
        bitmap = null
        request?.let(images::clear)
        request = null
        page = -1
    }

    fun release() {
        pending?.cancel()
        pending = null
        boundCid = 0
        sheet = null
        expected = -1
        clearPage()
    }

    private fun drawFrame() {
        val data = sheet ?: return
        val frame = data.frame(expected) ?: return clearPage()
        if (page != frame.page) {
            clearPage()
            page = frame.page
            val target = object : CustomTarget<Bitmap>() {
                override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                    if (this@SeekHudOverlay.request !== this) return
                    bitmap = resource
                    if (expected >= 0) drawFrame()
                }
                override fun onLoadCleared(placeholder: Drawable?) {
                    if (this@SeekHudOverlay.request === this) { preview.setImageDrawable(null); bitmap = null }
                }
            }
            request = target
            images.asBitmap().load(data.urls[page]).override(2048, 2048).fitCenter().disallowHardwareConfig().into(target)
            return
        }
        val source = bitmap ?: return
        val w = source.width / data.columns
        val h = source.height / data.rows
        if (w <= 0 || h <= 0) return
        preview.setImageBitmap(Bitmap.createBitmap(source, frame.x * w, frame.y * h, w, h))
        preview.visibility = View.VISIBLE
    }

    private var container: FrameLayout? = null
    private var rippleView: View? = null
    private var chevrons: List<TextView> = emptyList()
    private var deltaView: TextView? = null
    private var timeView: TextView? = null

    fun show(forward: Boolean, totalDeltaSec: Int, targetMs: Long, durationMs: Long) {
        val ctx = rootContainer.context
        val dm = ctx.resources.displayMetrics
        val dp = dm.density
        val halfW = (dm.widthPixels * 0.44f).toInt()
        val arcR = dm.heightPixels * 0.55f

        val hud = container ?: FrameLayout(ctx).apply {
            clipChildren = true
            val ripple = View(ctx).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#55FFFFFF"))
                }
                alpha = 0f
                val sz = (240f * dp).toInt()
                layoutParams = FrameLayout.LayoutParams(sz, sz, Gravity.CENTER)
            }
            addView(ripple)
            rippleView = ripple

            val contentCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            }
            val chevronRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val arrows = List(3) {
                TextView(ctx).apply {
                    textSize = 36f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    setPadding((4f * dp).toInt(), 0, (4f * dp).toInt(), 0)
                    alpha = 0.35f
                }
            }
            arrows.forEach { chevronRow.addView(it) }
            chevrons = arrows

            val delta = TextView(ctx).apply {
                textSize = 24f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(0, (8f * dp).toInt(), 0, (4f * dp).toInt())
            }
            val time = TextView(ctx).apply {
                textSize = 16f
                setTextColor(Color.parseColor("#DDFFFFFF"))
                gravity = Gravity.CENTER
            }
            contentCol.addView(preview, LinearLayout.LayoutParams((184 * dp).toInt(), (104 * dp).toInt()))
            contentCol.addView(chevronRow)
            contentCol.addView(delta)
            contentCol.addView(time)
            addView(contentCol)

            deltaView = delta
            timeView = time
            container = this
            rootContainer.addView(
                this,
                FrameLayout.LayoutParams(halfW, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END)
            )
        }

        expected = targetMs
        drawFrame()
        hud.background = GradientDrawable().apply {
            setColor(Color.parseColor("#66000000"))
            cornerRadii = if (forward) {
                floatArrayOf(arcR, arcR, 0f, 0f, 0f, 0f, arcR, arcR)
            } else {
                floatArrayOf(0f, 0f, arcR, arcR, arcR, arcR, 0f, 0f)
            }
        }
        (hud.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            val desiredGravity = if (forward) Gravity.END else Gravity.START
            if (lp.gravity != desiredGravity) {
                lp.gravity = desiredGravity
                hud.layoutParams = lp
            }
        }

        val arrowChar = if (forward) "▸" else "◂"
        chevrons.forEach { it.text = arrowChar }
        val sign = if (totalDeltaSec >= 0) "+" else ""
        deltaView?.text = "${sign}${totalDeltaSec} 秒"
        timeView?.text = "${FormatUtils.formatDuration(targetMs / 1000L)} / ${FormatUtils.formatDuration(durationMs / 1000L)}"

        hud.animate().cancel()
        if (hud.visibility != View.VISIBLE) {
            hud.alpha = 0f
            hud.visibility = View.VISIBLE
            hud.animate().alpha(1f).setDuration(120L).withLayer().start()
        } else {
            hud.alpha = 1f
        }

        rippleView?.let { r ->
            r.animate().cancel()
            r.scaleX = 0.25f
            r.scaleY = 0.25f
            r.alpha = 0.65f
            r.animate()
                .scaleX(2.6f)
                .scaleY(2.6f)
                .alpha(0f)
                .setDuration(320L)
                .withLayer()
                .start()
        }

        val ordered = if (forward) chevrons else chevrons.reversed()
        ordered.forEachIndexed { idx, tv ->
            tv.animate().cancel()
            tv.alpha = 0.3f
            tv.animate()
                .alpha(1f)
                .setStartDelay(idx * 55L)
                .setDuration(110L)
                .withEndAction {
                    tv.animate().alpha(0.35f).setDuration(140L).start()
                }
                .start()
        }
    }

    fun discardPreview() {
        expected = -1
        clearPage()
    }

    fun hideAnimated() {
        expected = -1
        container?.animate()?.alpha(0f)?.setDuration(200L)?.withEndAction {
            if (expected < 0) {
                container?.visibility = View.GONE
                clearPage()
            }
        }?.start()
    }
}
