// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import androidx.core.graphics.ColorUtils

/**
 * One folder in the snippets panel's chip row.
 *
 * It takes its colour from the keyboard's theme like the header and the rows do, because a
 * `TextView` left alone takes the *system's* -- dark text on a dark keyboard when the two disagree.
 */
internal object FolderChip {

    /** The smallest a tap target may be, in dp, both ways. */
    private const val MIN_SIZE = 48f
    private const val SIDE_PADDING = 14f

    fun create(
        context: Context,
        label: String,
        selected: Boolean,
        textColor: Int,
        textSizePx: Float,
        typeface: Typeface?,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        fun px(dp: Float) =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics).toInt()
        text = label
        minHeight = px(MIN_SIZE)
        minWidth = px(MIN_SIZE)
        setPadding(px(SIDE_PADDING), 0, px(SIDE_PADDING), 0)
        gravity = Gravity.CENTER
        maxLines = 1
        setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx)
        typeface?.let { this.typeface = it }
        // Also what a screen reader announces, which fading the others never was.
        isSelected = selected
        if (selected) {
            // Filled with the text colour, which every theme already keeps readable against the
            // keyboard, so the chip stands out on all of them.
            val fill = ColorUtils.setAlphaComponent(textColor, 0xFF)
            background = GradientDrawable().apply {
                cornerRadius = px(MIN_SIZE) / 2f
                color = ColorStateList.valueOf(fill)
            }
            setTextColor(readableOn(fill))
        } else {
            setTextColor(textColor)
        }
        setOnClickListener { onClick() }
    }

    /** Black or white, whichever reads better. One of the two is always above 4.5 : 1. */
    private fun readableOn(fill: Int): Int =
        if (ColorUtils.calculateContrast(Color.WHITE, fill) >= ColorUtils.calculateContrast(Color.BLACK, fill))
            Color.WHITE
        else Color.BLACK
}
