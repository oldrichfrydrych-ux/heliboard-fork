// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.View
import kotlin.math.min

/**
 * The bubble with the letter of a pressed key, in a theme that is round by design.
 *
 * Upstream's bubble is a square-cornered column that reaches down over the whole key, so the key that
 * turns into a pill and lights up under the finger would do so unseen. This one is round and ends
 * above the key. Only what is painted differs: the view keeps its size and its padding, because the
 * panel of a long press is placed by them.
 */
object KeyBubble {
    /** To be called with upstream's background already set. Leaves it alone in every other theme. */
    @JvmStatic
    fun roundFor(view: View) {
        if (ThemeResolver.active(view.context)?.shape?.roundedStyle != true) return
        val column = view.background ?: return
        val room = Rect()
        column.getPadding(room)
        view.background = Bubble(room, column.intrinsicWidth, column.intrinsicHeight)
    }

    private class Bubble(private val room: Rect, width: Int, height: Int) : GradientDrawable() {
        init {
            setColor(Color.WHITE) // coloured by a filter, like the one it replaces
            setSize(width, height)
        }

        override fun getPadding(padding: Rect): Boolean {
            padding.set(room)
            return true
        }

        /** As much room below the letter as above it, and not the rest, which is the key. */
        override fun setBounds(left: Int, top: Int, right: Int, bottom: Int) {
            val end = bottom - (room.bottom - room.top).coerceAtLeast(0)
            super.setBounds(left, top, right, end.coerceAtLeast(top))
            cornerRadius = min(right - left, bounds.height()) / 2f
        }
    }
}
