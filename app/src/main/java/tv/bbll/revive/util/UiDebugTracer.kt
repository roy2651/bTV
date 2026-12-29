package tv.bbll.revive.util

import android.view.KeyEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView

/**
 * Privacy-safe, zero-overhead-when-disabled UI input & focus diagnostic tracer for [AppLog].
 *
 * Only logs structural view metadata (resource ID name, class name, RecyclerView adapter position)
 * and TV navigation/control keycodes. Never logs text content, search queries, titles, cookies,
 * or user identifiers.
 */
object UiDebugTracer {

    fun isNavigationOrControlKey(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_ESCAPE,
        KeyEvent.KEYCODE_MENU,
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        KeyEvent.KEYCODE_MEDIA_REWIND,
        KeyEvent.KEYCODE_MEDIA_NEXT,
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> true
        else -> false
    }

    fun logKeyEvent(host: String, event: KeyEvent, focused: View?) {
        if (!AppLog.isEnabled(AppLog.Level.D)) return
        if (event.action != KeyEvent.ACTION_DOWN) return
        if (!isNavigationOrControlKey(event.keyCode)) return
        val keyName = KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_")
        AppLog.d(
            "Input",
            "[$host] key=$keyName repeat=${event.repeatCount} focus=${describeView(focused)}"
        )
    }

    fun attachFocusTracer(host: String, root: View) {
        root.viewTreeObserver.addOnGlobalFocusChangeListener { oldFocus, newFocus ->
            if (!AppLog.isEnabled(AppLog.Level.D)) return@addOnGlobalFocusChangeListener
            if (oldFocus === newFocus) return@addOnGlobalFocusChangeListener
            AppLog.d("Focus", "[$host] ${describeView(oldFocus)} -> ${describeView(newFocus)}")
        }
    }

    fun describeView(view: View?): String {
        if (view == null) return "null"
        val selfLabel = resourceEntryOrClass(view)
        val rv = findEnclosingRecyclerView(view) ?: return selfLabel
        val rvLabel = resourceEntryOrClass(rv)
        if (view === rv) return "$rvLabel[self]"
        val pos = runCatching {
            rv.findContainingViewHolder(view)?.bindingAdapterPosition
        }.getOrNull()
        val count = rv.adapter?.itemCount ?: 0
        return if (pos != null && pos != RecyclerView.NO_POSITION) {
            "$selfLabel@$rvLabel[$pos/$count]"
        } else {
            "$selfLabel@$rvLabel"
        }
    }

    private fun resourceEntryOrClass(view: View): String {
        val id = view.id
        if (id != View.NO_ID) {
            val name = runCatching { view.resources.getResourceEntryName(id) }.getOrNull()
            if (!name.isNullOrEmpty()) return name
        }
        return view.javaClass.simpleName.ifEmpty { "View" }
    }

    private fun findEnclosingRecyclerView(view: View): RecyclerView? {
        if (view is RecyclerView) return view
        var cur = view.parent
        while (cur is View) {
            if (cur is RecyclerView) return cur
            cur = cur.parent
        }
        return null
    }
}
