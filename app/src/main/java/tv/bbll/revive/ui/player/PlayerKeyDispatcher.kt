package tv.bbll.revive.ui.player

import android.view.KeyEvent
import android.view.View
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.ui.view.exoplayer.MyPlayerView

/**
 * Centralizes TV remote key event routing for [VideoPlayerFragment], keeping overlay priority
 * (settings -> related -> comments -> skip-clip -> controls -> seek/back guard) deterministic.
 */
class PlayerKeyDispatcher(
    private val playerViewProvider: () -> MyPlayerView,
    private val appPrefs: AppPreferences,
    private val isLiveProvider: () -> Boolean,
    private val currentFocusProvider: () -> View?,
    private val relatedControllerProvider: () -> PlayerRelatedController?,
    private val commentsControllerProvider: () -> PlayerCommentsController?,
    private val skipClipControllerProvider: () -> SkipClipController?,
    private val onRetryFailedPlayback: () -> Boolean,
    private val onTogglePlayPause: () -> Unit,
    private val onOpenSettingsMenu: () -> Unit,
    private val onToggleRelated: () -> Unit,
    private val onChannel: (Int) -> Unit,
    private val onSmoothSeek: (deltaSec: Int) -> Unit
) {

    fun dispatch(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        val playerView = playerViewProvider()
        if (playerView.settingView.visibility == View.VISIBLE) {
            return playerView.settingView.dispatchKeyEvent(event)
        }

        val related = relatedControllerProvider()
        if (related?.isVisible() == true) {
            return related.handleKeyEvent(event)
        }

        val comments = commentsControllerProvider()
        if (comments?.isVisible() == true) {
            return if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                comments.handleBackKey()
            } else {
                false
            }
        }

        val ctrl = playerView.controller
        if (ctrl.isControllerVisible()) {
            ctrl.resetAutoHide()
        }
        val isLive = isLiveProvider()

        if (isLive && !ctrl.isControllerVisible()) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    if (event.repeatCount == 0) onChannel(if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                        event.keyCode == KeyEvent.KEYCODE_CHANNEL_UP) -1 else 1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!onRetryFailedPlayback()) ctrl.show(preferTopMetadata = false)
                    return true
                }
            }
        }

        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (!ctrl.isControllerVisible()) {
                    // Only an unobstructed error prompt owns the confirm key.
                    if (onRetryFailedPlayback()) return true
                    onTogglePlayPause()
                    ctrl.show()
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                onTogglePlayPause()
                ctrl.show()
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!ctrl.isControllerVisible()) {
                    ctrl.show(preferTopMetadata = false)
                    true
                } else if (!isLive && !appPrefs.simpleKeyPress) {
                    val focused = currentFocusProvider()
                    if (focused != null && ctrl.isBottomControlButton(focused)) {
                        ctrl.hide()
                        onToggleRelated()
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (!ctrl.isControllerVisible() || (!isLive && ctrl.timeBar.isFocused)) {
                    ctrl.show(preferTopMetadata = true)
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_MENU -> {
                if (ctrl.isControllerVisible()) ctrl.hide()
                onOpenSettingsMenu()
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (!ctrl.isControllerVisible() && !isLive) {
                    onSmoothSeek(-appPrefs.seekIntervalSec)
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!ctrl.isControllerVisible() && !isLive) {
                    onSmoothSeek(appPrefs.seekIntervalSec)
                    true
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_BACK -> {
                if (skipClipControllerProvider()?.handleBackKey() == true) {
                    true
                } else if (ctrl.isControllerVisible()) {
                    ctrl.hide()
                    true
                } else if (ctrl.wasRecentlyHidden(1000L)) {
                    // Guard accidental player exit right after hiding controls
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }
}
