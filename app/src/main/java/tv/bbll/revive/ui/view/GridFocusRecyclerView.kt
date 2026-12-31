package tv.bbll.revive.ui.view

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.bbll.revive.util.AppLog
import tv.bbll.revive.util.UiDebugTracer

/**
 * TV-friendly RecyclerView with deterministic adapter-position D-pad navigation for
 * [GridLayoutManager] and configurable edge focus trapping.
 *
 * Used by both [tv.bbll.revive.ui.fragment.DynamicFragment] (allowing DPAD_LEFT from column 0
 * into the UP主 sidebar) and [tv.bbll.revive.ui.dialog.UserProfileDialog] (trapping all edges
 * and routing right-edge navigation to the quick-jump rail).
 */
class GridFocusRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {

    internal var paging: GridPaging? = null

    var onRequestLoadMore: (() -> Unit)? = null
    var onRequestLoadNewer: (() -> Unit)? = null
    var trapLeftEdge: Boolean = false
    var trapTopEdge: Boolean = false
    var enableLinearVerticalNavigation: Boolean = false
    var onTopEdgeEscape: (() -> Unit)? = null
    var onLeftEdgeEscape: (() -> Unit)? = null
    var onRightEdgeFocusSearch: ((currentPos: Int) -> View?)? = null
    var onPositionFocused: ((pos: Int) -> Unit)? = null
    var onPendingScrollTargetChanged: ((pos: Int) -> Unit)? = null
    var isHostAlive: (() -> Boolean)? = null

    var lastAdapterPos: Int = 0
    private var preferredColumn: Int = -1
    private var lastRepeatNavMs: Long = 0L
    private var suppressAutoScrollOnFocus: Boolean = false
    private var focusMoveGeneration: Int = 0

    override fun requestChildRectangleOnScreen(child: View, rect: Rect, immediate: Boolean): Boolean {
        if (suppressAutoScrollOnFocus) return false
        return super.requestChildRectangleOnScreen(child, rect, immediate)
    }

    private fun requestFocusWithoutAutoScroll(view: View) {
        suppressAutoScrollOnFocus = true
        try {
            view.requestFocus()
        } finally {
            suppressAutoScrollOnFocus = false
        }
    }

    // 4K thumbnails use substantially more GPU memory. Keep about one
    // extra row hot on constrained sets instead of retaining four rows.
    private val cacheLimit by lazy {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        when {
            manager.isLowRamDevice || manager.memoryClass <= 128 -> 4
            resources.displayMetrics.widthPixels >= 3200 -> 8
            else -> Int.MAX_VALUE
        }
    }

    override fun setItemViewCacheSize(size: Int) {
        super.setItemViewCacheSize(size.coerceAtMost(cacheLimit))
    }

    init {
        itemAnimator = null
        isFocusable = true
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && paging != null && (adapter?.itemCount ?: 0) == 0) {
                paging?.bottomTarget(0)?.requestFocus()
                return true
            }
            val grid = layoutManager as? GridLayoutManager
            if (grid != null) {
                if (handleGridKeyDown(grid, event)) return true
            } else {
                val lm = layoutManager as? LinearLayoutManager
                if (lm != null && lm.orientation == VERTICAL) {
                    if (enableLinearVerticalNavigation) {
                        if (handleLinearVerticalKeyDown(event)) return true
                    } else if (event.repeatCount > 0 &&
                        (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN || event.keyCode == KeyEvent.KEYCODE_DPAD_UP)
                    ) {
                        val now = System.currentTimeMillis()
                        if (now - lastRepeatNavMs < 85L) return true
                        lastRepeatNavMs = now
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleLinearVerticalKeyDown(event: KeyEvent): Boolean {
        val isDirectionKey = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT -> true
            else -> false
        }
        if (!isDirectionKey) return false

        val count = adapter?.itemCount ?: 0
        if (count <= 0) {
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                val escape = onTopEdgeEscape
                if (escape != null) {
                    escape.invoke()
                    return true
                }
                return trapTopEdge
            }
            return event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                trapLeftEdge
        }

        val focused = findFocus()
        val currentPos = if (focused != null && focused !== this) {
            findContainingViewHolder(focused)?.bindingAdapterPosition
                ?.takeIf { it != NO_POSITION }
                ?: lastAdapterPos
        } else {
            lastAdapterPos
        }.coerceIn(0, count - 1)

        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (currentPos >= count - 4) {
                    onRequestLoadMore?.invoke()
                }
                val nextPos = (currentPos + 1).coerceAtMost(count - 1)
                if (nextPos != currentPos) {
                    playSoundEffect(SoundEffectConstants.NAVIGATION_DOWN)
                    stepLinearFocusToPosition(nextPos, movingDown = true)
                } else {
                    onRequestLoadMore?.invoke()
                    val vh = findViewHolderForAdapterPosition(currentPos)
                    if (vh != null && vh.itemView.bottom > height - paddingBottom) {
                        scrollBy(0, vh.itemView.bottom - (height - paddingBottom))
                    }
                }
                true
            }

            KeyEvent.KEYCODE_DPAD_UP -> {
                if (currentPos <= 2) {
                    onRequestLoadNewer?.invoke()
                }
                if (currentPos == 0) {
                    if (event.repeatCount > 0) return true
                    val escape = onTopEdgeEscape
                    if (escape != null) {
                        escape.invoke()
                        return true
                    }
                    return trapTopEdge
                }
                playSoundEffect(SoundEffectConstants.NAVIGATION_UP)
                stepLinearFocusToPosition(currentPos - 1, movingDown = false)
                true
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val rightTarget = onRightEdgeFocusSearch?.invoke(currentPos)
                if (rightTarget != null && rightTarget.requestFocus()) {
                    playSoundEffect(SoundEffectConstants.NAVIGATION_RIGHT)
                }
                true
            }

            KeyEvent.KEYCODE_DPAD_LEFT -> trapLeftEdge

            else -> false
        }
    }

    /**
     * Handles deterministic grid D-pad navigation for [KeyEvent.ACTION_DOWN].
     * Also callable directly by a host dialog when focus was transiently held by the container.
     */
    fun handleGridKeyDown(grid: GridLayoutManager, event: KeyEvent, now: Long = System.currentTimeMillis()): Boolean {
        val isDirectionKey = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT -> true
            else -> false
        }
        if (!isDirectionKey) return false

        val count = adapter?.itemCount ?: 0
        if (count <= 0) {
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return leaveLeftEdge()
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                val escape = onTopEdgeEscape
                if (escape != null) {
                    escape.invoke()
                    return true
                }
                return false
            }
            return trapLeftEdge
        }

        val span = grid.spanCount.coerceAtLeast(1)
        val focused = findFocus()
        val currentPos = if (focused != null && focused !== this) {
            findContainingViewHolder(focused)?.bindingAdapterPosition
                ?.takeIf { it != NO_POSITION }
                ?: lastAdapterPos
        } else {
            lastAdapterPos
        }.coerceIn(0, count - 1)

        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (currentPos / span < (count - 1) / span && currentPos >= count - span * 4) {
                    onRequestLoadMore?.invoke()
                }
                if (event.repeatCount > 0) {
                    if (now - lastRepeatNavMs < 45L) return true
                    lastRepeatNavMs = now
                }
                val targetCol = if (preferredColumn in 0 until span) preferredColumn else (currentPos % span)
                preferredColumn = targetCol
                val nextRow = currentPos / span + 1
                val lastRow = (count - 1) / span
                val nextPos = if (nextRow <= lastRow) {
                    (nextRow * span + targetCol).coerceAtMost(count - 1)
                } else {
                    currentPos
                }
                if (nextPos != currentPos) {
                    playSoundEffect(SoundEffectConstants.NAVIGATION_DOWN)
                    stepGridFocusToPosition(nextPos, movingDown = true)
                } else {
                    val pages = paging
                    if (pages != null) pages.bottomTarget(currentPos)?.requestFocus()
                    else onRequestLoadMore?.invoke()
                    val vh = findViewHolderForAdapterPosition(currentPos)
                    if (vh != null && vh.itemView.bottom > height - paddingBottom) {
                        scrollBy(0, vh.itemView.bottom - (height - paddingBottom))
                    }
                }
                true
            }

            KeyEvent.KEYCODE_DPAD_UP -> {
                if (currentPos < span * 3) {
                    onRequestLoadNewer?.invoke()
                }
                if (currentPos < span) {
                    if (event.repeatCount > 0) return true
                    val escape = onTopEdgeEscape
                    if (escape != null) {
                        escape.invoke()
                        return true
                    }
                    return false
                }
                if (event.repeatCount > 0) {
                    if (now - lastRepeatNavMs < 45L) return true
                    lastRepeatNavMs = now
                }
                val targetCol = if (preferredColumn in 0 until span) preferredColumn else (currentPos % span)
                preferredColumn = targetCol
                val prevRow = (currentPos / span - 1).coerceAtLeast(0)
                val prevPos = (prevRow * span + targetCol).coerceAtMost(count - 1)
                playSoundEffect(SoundEffectConstants.NAVIGATION_UP)
                stepGridFocusToPosition(prevPos, movingDown = false)
                true
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (currentPos % span < span - 1 && currentPos + 1 < count) {
                    val nextPos = currentPos + 1
                    preferredColumn = nextPos % span
                    playSoundEffect(SoundEffectConstants.NAVIGATION_RIGHT)
                    moveFocusToPosition(nextPos, preservePreferredColumn = true)
                } else {
                    val rightTarget = onRightEdgeFocusSearch?.invoke(currentPos)
                    if (rightTarget != null && rightTarget.requestFocus()) {
                        playSoundEffect(SoundEffectConstants.NAVIGATION_RIGHT)
                    }
                }
                true
            }

            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (currentPos % span > 0) {
                    val prevPos = currentPos - 1
                    preferredColumn = prevPos % span
                    playSoundEffect(SoundEffectConstants.NAVIGATION_LEFT)
                    moveFocusToPosition(prevPos, preservePreferredColumn = true)
                    true
                } else {
                    leaveLeftEdge()
                }
            }

            else -> false
        }
    }

    private fun leaveLeftEdge(): Boolean {
        val escape = onLeftEdgeEscape ?: return trapLeftEdge
        escape()
        return true
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        val next = super.focusSearch(focused, direction)
        val shouldTrap = direction == View.FOCUS_DOWN ||
            direction == View.FOCUS_RIGHT ||
            (trapLeftEdge && direction == View.FOCUS_LEFT) ||
            (trapTopEdge && direction == View.FOCUS_UP)
        if (focused != null && shouldTrap) {
            if (next == null || !isInsideSelf(next)) {
                // Series lanes use platform navigation between a header and its horizontal cards.
                // Only hand off to paging once Down has no remaining target inside the last lane.
                if (direction == View.FOCUS_DOWN && paging != null && layoutManager !is GridLayoutManager) {
                    val position = findContainingViewHolder(focused)?.bindingAdapterPosition
                    if (position != null && position >= 0 && position == (adapter?.itemCount ?: 0) - 1) {
                        return paging?.bottomTarget(position) ?: focused
                    }
                }
                if (direction == View.FOCUS_RIGHT) {
                    val pos = findContainingViewHolder(focused)?.bindingAdapterPosition
                        ?.takeIf { it != NO_POSITION }
                        ?: lastAdapterPos
                    val target = onRightEdgeFocusSearch?.invoke(pos)
                    if (target != null) return target
                }
                return focused
            }
        }
        return next
    }

    fun isInsideSelf(view: View): Boolean {
        if (view === this) return true
        var cur = view.parent
        while (cur != null) {
            if (cur === this) return true
            cur = cur.parent
        }
        return false
    }

    /**
     * Temporarily focuses this RecyclerView itself so scrolling off-screen never detaches a
     * focused child ViewHolder and lets Android jump focus to an unrelated header button.
     */
    fun holdFocusOnSelf() {
        val prev = descendantFocusability
        descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        requestFocus()
        descendantFocusability = prev
    }

    fun scrollPositionToCenter(targetPos: Int) {
        val lm = layoutManager as? LinearLayoutManager
        if (lm != null && height > 0) {
            val approxH = getChildAt(0)?.height?.takeIf { it > 0 } ?: (height / 2)
            lm.scrollToPositionWithOffset(targetPos, ((height - approxH) / 3).coerceAtLeast(0))
        } else {
            scrollToPosition(targetPos)
        }
    }

    /**
     * Smooth 1-row step for vertical linear lists (e.g. UP sidebar, Settings rows):
     * keeps 1-row lookahead margin so the next ViewHolder is always already attached,
     * avoiding artificial throttle stutter or center-snap jumps during fast key repeats.
     */
    private fun stepLinearFocusToPosition(targetPos: Int, movingDown: Boolean) {
        val count = adapter?.itemCount ?: 0
        if (count <= 0) return
        val safePos = targetPos.coerceIn(0, count - 1)
        val moveGen = ++focusMoveGeneration
        lastAdapterPos = safePos
        onPositionFocused?.invoke(safePos)

        val vh = findViewHolderForAdapterPosition(safePos)
        if (vh != null) {
            val itemView = vh.itemView
            requestFocusWithoutAutoScroll(itemView)
            stopScroll()
            val lookahead = itemView.height.coerceIn(0, (height / 4).coerceAtLeast(0))
            val minTop = paddingTop + if (!movingDown && safePos > 0) lookahead else 0
            val maxBottom = height - paddingBottom - if (movingDown && safePos < count - 1) lookahead else 0
            if (itemView.top < minTop) {
                scrollBy(0, itemView.top - minTop)
            } else if (itemView.bottom > maxBottom) {
                scrollBy(0, itemView.bottom - maxBottom)
            }
            return
        }

        val aliveCheck = isHostAlive ?: { isAttachedToWindow }
        holdFocusOnSelf()
        scrollToPosition(safePos)
        focusPositionAfterLayout(
            targetPos = safePos,
            attempt = 0,
            isAlive = aliveCheck,
            shouldContinue = { focusMoveGeneration == moveGen },
            alignBottom = movingDown
        )
    }

    /**
     * Smooth 1-row step for grid lists: keeps a partial-row lookahead margin so the next row's
     * ViewHolder stays attached and laid out, avoiding center-snap jumps during fast D-pad repeats.
     */
    private fun stepGridFocusToPosition(targetPos: Int, movingDown: Boolean) {
        val count = adapter?.itemCount ?: 0
        if (count <= 0) return
        val safePos = targetPos.coerceIn(0, count - 1)
        val moveGen = ++focusMoveGeneration
        lastAdapterPos = safePos
        onPositionFocused?.invoke(safePos)

        val approxRowH = getChildAt(0)?.height?.takeIf { it > 0 } ?: (height / 3).coerceAtLeast(1)
        // Use existing clipToPadding=false padding as natural lookahead so the next row stays
        // attached (vh != null) while keeping steady-state downward alignment identical
        // to the clamped page-end alignment across all screen densities.
        val minPeekPx = (8f * resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val topLookahead = if (paddingTop >= minPeekPx) 0 else minPeekPx
        val bottomLookahead = if (paddingBottom >= minPeekPx) 0 else minPeekPx
        val span = (layoutManager as? GridLayoutManager)?.spanCount?.coerceAtLeast(1) ?: 1
        val isFirstRow = safePos < span

        val vh = findViewHolderForAdapterPosition(safePos)
        if (vh != null) {
            val itemView = vh.itemView
            requestFocusWithoutAutoScroll(itemView)
            stopScroll()
            val minTop = paddingTop + if (!movingDown && !isFirstRow) topLookahead else 0
            val maxBottom = height - paddingBottom - if (movingDown) bottomLookahead else 0
            val dy = when {
                itemView.top < minTop -> itemView.top - minTop
                itemView.bottom > maxBottom -> itemView.bottom - maxBottom
                else -> 0
            }
            if (dy != 0) scrollBy(0, dy)
            if (AppLog.isEnabled(AppLog.Level.D)) {
                AppLog.d(
                    "GridFocus",
                    "stepGrid ${UiDebugTracer.describeView(this)} dir=${if (movingDown) "DOWN" else "UP"} pos=$safePos/$count attached=true top=${itemView.top} bottom=${itemView.bottom} dy=$dy"
                )
            }
            return
        }

        if (AppLog.isEnabled(AppLog.Level.D)) {
            AppLog.d(
                "GridFocus",
                "stepGrid ${UiDebugTracer.describeView(this)} dir=${if (movingDown) "DOWN" else "UP"} pos=$safePos/$count attached=false"
            )
        }

        val aliveCheck = isHostAlive ?: { isAttachedToWindow }
        onPendingScrollTargetChanged?.invoke(safePos)
        holdFocusOnSelf()
        val lm = layoutManager as? LinearLayoutManager
        val targetTopOffset = if (lm != null && height > 0) {
            if (movingDown) {
                (height - paddingBottom - bottomLookahead - approxRowH).coerceAtLeast(paddingTop)
            } else {
                paddingTop + if (!isFirstRow) topLookahead else 0
            }
        } else {
            null
        }
        if (lm != null && targetTopOffset != null) {
            lm.scrollToPositionWithOffset(safePos, targetTopOffset)
        } else {
            scrollToPosition(safePos)
        }
        focusPositionAfterLayout(
            targetPos = safePos,
            attempt = 0,
            isAlive = aliveCheck,
            shouldContinue = { focusMoveGeneration == moveGen },
            alignBottom = movingDown,
            targetTopOffset = targetTopOffset,
            onPendingScrollEnd = { onPendingScrollTargetChanged?.invoke(NO_POSITION) },
            onFocused = if (safePos == count - 1) {
                { onRequestLoadMore?.invoke() }
            } else {
                null
            }
        )
    }

    fun moveFocusToPosition(
        targetPos: Int,
        alignBottom: Boolean = false,
        preservePreferredColumn: Boolean = false,
        isAlive: () -> Boolean = { isAttachedToWindow },
        onPendingScrollStart: ((Int) -> Unit)? = null,
        onPendingScrollEnd: (() -> Unit)? = null,
        onFocused: (() -> Unit)? = null
    ) {
        val count = adapter?.itemCount ?: 0
        if (count <= 0) return
        val safePos = targetPos.coerceIn(0, count - 1)
        if (!preservePreferredColumn) {
            preferredColumn = -1
        }
        val moveGen = ++focusMoveGeneration
        lastAdapterPos = safePos
        onPositionFocused?.invoke(safePos)

        val vh = findViewHolderForAdapterPosition(safePos)
        if (vh != null) {
            val itemView = vh.itemView
            // Focus the target FIRST while attached so scrolling never detaches a focused view.
            requestFocusWithoutAutoScroll(itemView)
            stopScroll()
            val minTop = paddingTop
            val maxBottom = height - paddingBottom
            if (itemView.top < minTop) {
                scrollBy(0, itemView.top - minTop)
            } else if (itemView.bottom > maxBottom) {
                scrollBy(0, itemView.bottom - maxBottom)
            }
            onFocused?.invoke()
            return
        }

        val effectiveAlignBottom = alignBottom || safePos == count - 1
        val aliveCheck = isHostAlive ?: isAlive
        onPendingScrollStart?.invoke(safePos)
        onPendingScrollTargetChanged?.invoke(safePos)
        holdFocusOnSelf()
        if (effectiveAlignBottom) {
            scrollToPosition(safePos)
        } else {
            scrollPositionToCenter(safePos)
        }
        focusPositionAfterLayout(
            targetPos = safePos,
            attempt = 0,
            isAlive = aliveCheck,
            shouldContinue = { focusMoveGeneration == moveGen },
            alignBottom = effectiveAlignBottom,
            onPendingScrollEnd = {
                onPendingScrollTargetChanged?.invoke(NO_POSITION)
                onPendingScrollEnd?.invoke()
            },
            onFocused = onFocused ?: if (safePos == count - 1) {
                { onRequestLoadMore?.invoke() }
            } else {
                null
            }
        )
    }

    fun focusPositionAfterLayout(
        targetPos: Int,
        attempt: Int = 0,
        isAlive: () -> Boolean = { isAttachedToWindow },
        shouldContinue: () -> Boolean = { true },
        alignBottom: Boolean = false,
        targetTopOffset: Int? = null,
        onPendingScrollEnd: (() -> Unit)? = null,
        onFocused: (() -> Unit)? = null
    ) {
        postOnAnimation {
            if (!isAlive() || !shouldContinue()) return@postOnAnimation
            // A pending row must not take focus back after Left/Back returned to the rail.
            if (paging != null && !hasFocus()) {
                onPendingScrollEnd?.invoke()
                return@postOnAnimation
            }
            val count = adapter?.itemCount ?: 0
            if (count <= 0) {
                onPendingScrollEnd?.invoke()
                return@postOnAnimation
            }
            val safePos = targetPos.coerceIn(0, count - 1)
            val vh = findViewHolderForAdapterPosition(safePos)
            if (vh != null) {
                onPendingScrollEnd?.invoke()
                lastAdapterPos = safePos
                onPositionFocused?.invoke(safePos)
                requestFocusWithoutAutoScroll(vh.itemView)
                stopScroll()
                onFocused?.invoke()
            } else if (attempt < 10) {
                val lm = layoutManager as? LinearLayoutManager
                if (lm != null && targetTopOffset != null) {
                    lm.scrollToPositionWithOffset(safePos, targetTopOffset)
                } else if (alignBottom) {
                    scrollToPosition(safePos)
                } else {
                    scrollPositionToCenter(safePos)
                }
                focusPositionAfterLayout(
                    targetPos = safePos,
                    attempt = attempt + 1,
                    isAlive = isAlive,
                    shouldContinue = shouldContinue,
                    alignBottom = alignBottom,
                    targetTopOffset = targetTopOffset,
                    onPendingScrollEnd = onPendingScrollEnd,
                    onFocused = onFocused
                )
            } else {
                AppLog.w("GridFocus", "focusPositionAfterLayout timeout ${UiDebugTracer.describeView(this)} target=$safePos/$count")
                onPendingScrollEnd?.invoke()
                getChildAt((childCount - 1).takeIf { alignBottom } ?: 0)?.let {
                    requestFocusWithoutAutoScroll(it)
                }
                onFocused?.invoke()
            }
        }
    }
}
