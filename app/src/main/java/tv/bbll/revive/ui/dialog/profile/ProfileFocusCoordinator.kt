package tv.bbll.revive.ui.dialog.profile

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.bbll.revive.ui.view.GridFocusRecyclerView

/**
 * Coordinates dialog-level TV D-pad focus trapping, detached ViewHolder focus recovery,
 * repeat-key throttling for linear lists, and quick-jump rail transitions in
 * [tv.bbll.revive.ui.dialog.UserProfileDialog].
 */
class ProfileFocusCoordinator(
    private val isHostShowing: () -> Boolean,
    private val activeRecyclerProvider: () -> GridFocusRecyclerView?,
    private val quickJumpRailProvider: () -> ProfileQuickJumpRail?,
    private val onReleaseFocusToTop: () -> Unit,
    private val onInterceptTopEdgeUp: () -> Boolean = { false },
    private val onTriggerLoadMore: () -> Unit,
    private val onTriggerLoadNewer: () -> Unit = {},
    private val onUpdateQuickJumpRail: () -> Unit,
    private val onUserDpadInteraction: () -> Unit
) {

    var lastListAdapterPos: Int = 0
    var lastFocusedInActiveList: Boolean = false
    var pendingScrollTargetPos: Int = RecyclerView.NO_POSITION

    private var lastDpadKeyCode: Int = 0
    private var lastDpadTimeMs: Long = 0L
    private var lastRepeatNavTimeMs: Long = 0L

    fun resetForTabSwitch() {
        lastFocusedInActiveList = false
        lastListAdapterPos = 0
        pendingScrollTargetPos = RecyclerView.NO_POSITION
    }

    fun resetForFilterChange() {
        lastListAdapterPos = 0
        pendingScrollTargetPos = RecyclerView.NO_POSITION
    }

    fun attachGlobalFocusGuard(root: View) {
        root.viewTreeObserver.addOnGlobalFocusChangeListener { oldFocus, newFocus ->
            if (!isHostShowing()) return@addOnGlobalFocusChangeListener
            val rail = quickJumpRailProvider()
            if (rail != null && rail.containsFocus(newFocus)) {
                lastFocusedInActiveList = false
                return@addOnGlobalFocusChangeListener
            }
            val rv = activeRecyclerProvider() ?: return@addOnGlobalFocusChangeListener
            val newInList = newFocus != null && rv.isInsideSelf(newFocus)
            if (newInList) {
                lastFocusedInActiveList = true
                if (newFocus !== rv && pendingScrollTargetPos == RecyclerView.NO_POSITION) {
                    rv.findContainingViewHolder(newFocus!!)?.bindingAdapterPosition
                        ?.takeIf { it != RecyclerView.NO_POSITION }
                        ?.let {
                            lastListAdapterPos = it
                            rv.lastAdapterPos = it
                            onUpdateQuickJumpRail()
                        }
                }
                return@addOnGlobalFocusChangeListener
            }

            if (pendingScrollTargetPos != RecyclerView.NO_POSITION) {
                return@addOnGlobalFocusChangeListener
            }

            // When RecyclerView detaches/recycles a focused ViewHolder during fast scroll,
            // oldFocus.parent is already null; lastFocusedInActiveList catches that escape.
            val wasInList = lastFocusedInActiveList || (oldFocus != null && rv.isInsideSelf(oldFocus))
            if (wasInList) {
                if (oldFocus != null && oldFocus !== rv && isViewDescendant(rv, oldFocus)) {
                    rv.findContainingViewHolder(oldFocus)?.bindingAdapterPosition
                        ?.takeIf { it != RecyclerView.NO_POSITION }
                        ?.let {
                            lastListAdapterPos = it
                            rv.lastAdapterPos = it
                        }
                }
                val recentNonUp = lastDpadKeyCode != KeyEvent.KEYCODE_DPAD_UP &&
                    (System.currentTimeMillis() - lastDpadTimeMs) < 800L
                if (recentNonUp) {
                    val count = rv.adapter?.itemCount ?: 0
                    if (count > 0) {
                        val targetPos = lastListAdapterPos.coerceIn(0, count - 1)
                        rv.requestFocus()
                        focusRecyclerPositionAfterLayout(rv, targetPos)
                    }
                } else {
                    lastFocusedInActiveList = false
                }
            }
        }
    }

    fun configureRecyclerView(rv: GridFocusRecyclerView) {
        rv.setItemViewCacheSize(12)
        rv.trapLeftEdge = true
        rv.onRequestLoadMore = { onTriggerLoadMore() }
        rv.onRequestLoadNewer = { onTriggerLoadNewer() }
        rv.onTopEdgeEscape = {
            if (!onInterceptTopEdgeUp()) {
                lastFocusedInActiveList = false
                onReleaseFocusToTop()
            }
        }
        rv.onRightEdgeFocusSearch = { currentPos ->
            val rail = quickJumpRailProvider()
            if (rail != null && rail.isVisible) {
                lastListAdapterPos = currentPos
                rv.lastAdapterPos = currentPos
                lastFocusedInActiveList = false
                onUpdateQuickJumpRail()
                rail.btnJumpTop
            } else {
                null
            }
        }
        rv.onPositionFocused = { pos ->
            lastListAdapterPos = pos
            lastFocusedInActiveList = true
            onUpdateQuickJumpRail()
        }
        rv.onPendingScrollTargetChanged = { pos ->
            pendingScrollTargetPos = pos
        }
        rv.isHostAlive = isHostShowing
    }

    fun handleDispatchKeyEvent(event: KeyEvent, currentFocus: View?): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val now = System.currentTimeMillis()
        val isDpad = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT -> true
            else -> false
        }
        if (isDpad) {
            lastDpadKeyCode = event.keyCode
            lastDpadTimeMs = now
            onUserDpadInteraction()
        }
        val rail = quickJumpRailProvider()
        if (rail != null && rail.containsFocus(currentFocus)) {
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                returnFocusFromQuickJumpRail()
                return true
            }
        }
        val rv = activeRecyclerProvider() ?: return false
        val focusInList = (currentFocus != null && rv.isInsideSelf(currentFocus)) ||
            (currentFocus == null && lastFocusedInActiveList)
        if (!focusInList || !isDpad) return false

        val grid = rv.layoutManager as? GridLayoutManager
        if (grid != null) {
            rv.lastAdapterPos = lastListAdapterPos
            return rv.handleGridKeyDown(grid, event, now)
        }

        // LinearLayoutManager (Dynamics tab)
        if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            onTriggerLoadMore()
        }
        if (event.repeatCount > 0 &&
            (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN || event.keyCode == KeyEvent.KEYCODE_DPAD_UP)
        ) {
            if (now - lastRepeatNavTimeMs < 90L) return true
            lastRepeatNavTimeMs = now
        }
        return false
    }

    fun returnFocusFromQuickJumpRail() {
        val rv = activeRecyclerProvider() ?: return
        val count = rv.adapter?.itemCount ?: 0
        if (count <= 0) {
            lastFocusedInActiveList = false
            onReleaseFocusToTop()
            return
        }
        val targetPos = lastListAdapterPos.coerceIn(0, count - 1)
        if (rv.layoutManager is GridLayoutManager) {
            moveGridFocusTo(rv, targetPos)
        } else {
            lastListAdapterPos = targetPos
            rv.lastAdapterPos = targetPos
            lastFocusedInActiveList = true
            onUpdateQuickJumpRail()
            val vh = rv.findViewHolderForAdapterPosition(targetPos)
            if (vh != null) {
                vh.itemView.requestFocus()
            } else {
                rv.requestFocus()
                rv.scrollToPosition(targetPos)
                focusRecyclerPositionAfterLayout(rv, targetPos)
            }
        }
    }

    fun jumpActiveListToEdge(toBottom: Boolean) {
        val rv = activeRecyclerProvider() ?: return
        val count = rv.adapter?.itemCount ?: 0
        if (count <= 0) return
        val targetPos = if (toBottom) count - 1 else 0
        if (rv.layoutManager is GridLayoutManager) {
            moveGridFocusTo(rv, targetPos, alignBottom = toBottom)
        } else {
            pendingScrollTargetPos = targetPos
            lastListAdapterPos = targetPos
            rv.lastAdapterPos = targetPos
            lastFocusedInActiveList = true
            onUpdateQuickJumpRail()
            rv.holdFocusOnSelf()
            rv.scrollToPosition(targetPos)
            focusRecyclerPositionAfterLayout(
                rv = rv,
                targetPos = targetPos,
                alignBottom = toBottom,
                onFocused = if (toBottom) {
                    { onTriggerLoadMore() }
                } else {
                    null
                }
            )
        }
    }

    fun moveGridFocusTo(rv: GridFocusRecyclerView, targetPos: Int, alignBottom: Boolean = false) {
        rv.moveFocusToPosition(
            targetPos = targetPos,
            alignBottom = alignBottom,
            isAlive = isHostShowing,
            onPendingScrollStart = { pos -> pendingScrollTargetPos = pos },
            onPendingScrollEnd = { pendingScrollTargetPos = RecyclerView.NO_POSITION },
            onFocused = if (alignBottom) {
                { onTriggerLoadMore() }
            } else {
                null
            }
        )
    }

    fun focusRecyclerPositionAfterLayout(
        rv: GridFocusRecyclerView,
        targetPos: Int,
        shouldContinue: () -> Boolean = { true },
        alignBottom: Boolean = false,
        onFocused: (() -> Unit)? = null
    ) {
        rv.focusPositionAfterLayout(
            targetPos = targetPos,
            attempt = 0,
            isAlive = isHostShowing,
            shouldContinue = shouldContinue,
            alignBottom = alignBottom,
            onPendingScrollEnd = { pendingScrollTargetPos = RecyclerView.NO_POSITION },
            onFocused = onFocused
        )
    }

    private fun isViewDescendant(parent: ViewGroup, child: View): Boolean {
        var cur = child.parent
        while (cur != null) {
            if (cur === parent) return true
            cur = cur.parent
        }
        return false
    }
}
