// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import helium314.keyboard.panel.Spoken
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import helium314.keyboard.theming.Readable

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
        typeface: Typeface?,
        onClick: () -> Unit,
    ): TextView = TextView(context).apply {
        fun px(dp: Float) =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics).toInt()
        text = label
        minHeight = px(MIN_SIZE)
        minWidth = px(MIN_SIZE)
        gravity = Gravity.CENTER
        maxLines = 1
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface?.let { this.typeface = it }
        // Also what a screen reader announces, which fading the others never was.
        isSelected = selected
        if (selected) {
            // Filled with the text colour, which every theme already keeps readable against the
            // keyboard, so the chip stands out on all of them.
            val fill = ColorUtils.setAlphaComponent(textColor, 0xFF)
            val pill = GradientDrawable().apply {
                cornerRadius = px(MIN_SIZE) / 2f
                color = ColorStateList.valueOf(fill)
            }
            // Drawn smaller than it can be tapped, or it would fill the strip from edge to edge.
            background = InsetDrawable(pill, px(2f), px(5f), px(2f), px(5f))
            setTextColor(Readable.blackOrWhite(fill))
        } else {
            setTextColor(textColor)
        }
        setPadding(px(SIDE_PADDING), 0, px(SIDE_PADDING), 0) // after the background, which brings its own
        setOnClickListener { onClick() }
        Spoken.asButton(this)
    }
}
