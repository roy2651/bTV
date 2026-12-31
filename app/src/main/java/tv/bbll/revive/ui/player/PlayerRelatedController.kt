package tv.bbll.revive.ui.player

import android.content.Context
import android.view.KeyEvent
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import tv.bbll.revive.R
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.util.ImageUrlUtils

/**
 * Self-contained controller for the player's horizontal related-videos overlay rail,
 * including background preloading, thumbnail pre-warming, and D-pad dismiss handling.
 */
class PlayerRelatedController(
    private val rootView: View,
    private val context: Context,
    private val networkManager: NetworkManager,
    private val isLiveProvider: () -> Boolean,
    private val aidProvider: () -> Long,
    private val bvidProvider: () -> String,
    private val isHostAlive: () -> Boolean,
    private val onSelectVideo: (MediaCardItem) -> Unit,
    private val onLongClick: (MediaCardItem) -> Boolean,
    private val onDismissToControls: () -> Unit
) {

    var cards: List<MediaCardItem> = emptyList()
        private set
    private var loaded: Boolean = false
    private var generation = 0
    private var adapter: VideoGridAdapter? = null

    init {
        rootView.findViewById<View>(R.id.button_close_related)?.setOnClickListener {
            hide()
        }
    }

    fun isVisible(): Boolean =
        rootView.findViewById<View>(R.id.view_related)?.visibility == View.VISIBLE

    fun hide() {
        rootView.findViewById<View>(R.id.view_related)?.visibility = View.GONE
    }

    fun handleKeyEvent(event: KeyEvent): Boolean {
        if (!isVisible()) return false
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_BACK -> {
                hide()
                onDismissToControls()
                true
            }
            else -> false
        }
    }

    fun reset() {
        generation++
        loaded = false
        cards = emptyList()
        adapter?.submitList(emptyList())
        hide()
    }

    fun preload() {
        if (isLiveProvider() || loaded) return
        val aid = aidProvider()
        val bvid = bvidProvider()
        if (aid <= 0L && bvid.isEmpty()) return
        val currentAdapter = ensureAdapter() ?: return
        val request = ++generation
        networkManager.getRelatedVideo(
            aid.takeIf { it > 0L },
            bvid.takeIf { it.isNotEmpty() },
            object : NetResultCallback<BaseResponse<List<VideoModel>>> {
                override fun onResponse(response: BaseResponse<List<VideoModel>>?) {
                    if (!isHostAlive() || request != generation) return
                    val mapped = response?.data.orEmpty()
                        .filter { !it.title.isNullOrBlank() }
                        .map { MediaCardMapper.fromVideo(it) }
                    if (mapped.isNotEmpty()) {
                        loaded = true
                        cards = mapped
                        currentAdapter.submitList(mapped, false)
                        mapped.take(5).forEach { c ->
                            val thumb = ImageUrlUtils.videoThumb(context, c.coverUrl)
                            if (thumb.url.isNotEmpty()) {
                                Glide.with(context.applicationContext)
                                    .load(thumb.url)
                                    .override(thumb.width, thumb.height)
                                    .preload()
                            }
                        }
                        if (isVisible()) {
                            val rv = rootView.findViewById<RecyclerView>(R.id.recyclerViewRelated)
                            rv?.post { if (request == generation && isVisible()) rv.getChildAt(0)?.requestFocus() }
                        }
                    }
                }

                override fun onFailure(th: Throwable?) {}
            }
        )
    }

    fun toggle() {
        val relatedContainer = rootView.findViewById<View>(R.id.view_related) ?: return
        if (relatedContainer.visibility == View.VISIBLE) {
            relatedContainer.visibility = View.GONE
            return
        }
        ensureAdapter()
        relatedContainer.alpha = 0f
        relatedContainer.translationY = 24f
        relatedContainer.visibility = View.VISIBLE
        relatedContainer.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(140L)
            .withLayer()
            .start()
        val rv = rootView.findViewById<RecyclerView>(R.id.recyclerViewRelated)
        if (loaded) {
            rv?.post {
                rv.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                    ?: rv.getChildAt(0)?.requestFocus()
            }
        } else {
            preload()
        }
    }

    private fun ensureAdapter(): VideoGridAdapter? {
        adapter?.let { return it }
        val relatedContainer = rootView.findViewById<View>(R.id.view_related) ?: return null
        val rv = rootView.findViewById<RecyclerView>(R.id.recyclerViewRelated) ?: return null
        rv.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        rv.setHasFixedSize(true)
        rv.setItemViewCacheSize(10)
        val cardWidth = (context.resources.displayMetrics.widthPixels * 0.24f).toInt()
        val created = VideoGridAdapter(itemWidthPx = cardWidth, onLongClick = onLongClick) { item ->
            relatedContainer.visibility = View.GONE
            onSelectVideo(item)
        }
        rv.adapter = created
        adapter = created
        return created
    }
}
