package io.github.qbh21.vitrine

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Turns the remote's Settings and Input keys into Vitrine's own panel, in every app. On many TVs both
 * are "global keys" sent straight to the maker's menus, so no app sees them; an accessibility service's
 * key filter is the one place that gets them first. It only looks at key codes: every other key goes
 * on untouched, and it receives no events and can't read the screen.
 *
 * Off unless switched on (see the README); turning it off brings the TV's own menus back.
 */
class RemoteKeysService : AccessibilityService() {
    override fun onKeyEvent(event: KeyEvent): Boolean {
        val page = when (event.keyCode) {
            KeyEvent.KEYCODE_SETTINGS -> PanelActivity.SETTINGS
            KeyEvent.KEYCODE_TV_INPUT -> PanelActivity.SOURCES
            else -> return false
        }
        if (event.action == KeyEvent.ACTION_UP) {
            try {
                PanelActivity.open(this, page)
            } catch (e: Exception) {
                return false   // couldn't open the panel: let the TV's own menu have the key
            }
        }
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {}

    override fun onInterrupt() {}
}
