// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.panel

import android.os.Bundle
import android.view.View
import android.widget.Button
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat

/** What a screen reader says about the views of the panels, beyond their texts. */
object Spoken {

    /** [isOn] is for a button that stays on or off. It is asked each time, so it may change. */
    fun asButton(view: View, isOn: (() -> Boolean)? = null) {
        ViewCompat.setAccessibilityDelegate(view, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
                if (isOn == null) return
                info.isCheckable = true
                info.setChecked(if (isOn()) AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE else AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE)
            }
        })
    }

    /** For a button that shows and hides something: whether that is there now. */
    fun opens(view: View, isOpen: () -> Boolean) {
        ViewCompat.setAccessibilityDelegate(view, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.addAction(if (isOpen()) AccessibilityActionCompat.ACTION_COLLAPSE else AccessibilityActionCompat.ACTION_EXPAND)
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                val wanted = when (action) {
                    AccessibilityNodeInfoCompat.ACTION_EXPAND -> true
                    AccessibilityNodeInfoCompat.ACTION_COLLAPSE -> false
                    else -> return super.performAccessibilityAction(host, action, args)
                }
                return wanted != isOpen() && host.performClick()
            }
        })
    }

    /** "Double-tap to [does]" instead of "to activate". */
    fun tap(view: View, does: String) =
        ViewCompat.replaceAccessibilityAction(view, AccessibilityActionCompat.ACTION_CLICK, does, null)

    fun hold(view: View, does: String) =
        ViewCompat.replaceAccessibilityAction(view, AccessibilityActionCompat.ACTION_LONG_CLICK, does, null)
}
