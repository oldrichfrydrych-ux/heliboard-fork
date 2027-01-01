// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.graphics.Color
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils

/** Colours that are worked out from what they lie on, where no theme can say them. */
object Readable {

    /**
     * What is drawn on an Enter key filled with [accent]: white, or dark grey where white would be
     * the paler of the two. One of them always has a contrast above 3:1.
     */
    @ColorInt fun onAccent(@ColorInt accent: Int): Int = better(Color.WHITE, Color.DKGRAY, accent)

    /** Black or white. One of them always has a contrast above 4.5:1. */
    @ColorInt fun blackOrWhite(@ColorInt background: Int): Int = better(Color.WHITE, Color.BLACK, background)

    /**
     * [color], made darker or lighter only as far as it takes to be read as text on [background].
     *
     * The accent of a keyboard theme is chosen to fill a key. As the word on a button of a dialog the
     * pale ones could not be seen: Soft Lavender had 1.5:1.
     */
    @ColorInt fun asText(@ColorInt color: Int, @ColorInt background: Int): Int {
        val hsl = FloatArray(3).also { ColorUtils.colorToHSL(color, it) }
        val step = if (blackOrWhite(background) == Color.BLACK) -0.01f else 0.01f
        var result = color
        while (!ThemeContrast.passes(result, background) && hsl[2] in 0f..1f) {
            hsl[2] += step
            result = ColorUtils.HSLToColor(hsl)
        }
        return result
    }

    /**
     * The colour of the letters where keys have no borders. They then lie on the [ground] and not on
     * the key they were chosen for, which only matters in a theme whose keys and ground are opposites.
     * [onGround] is what the theme writes the suggestions in.
     */
    @ColorInt fun withoutBorders(@ColorInt letters: Int, @ColorInt ground: Int, @ColorInt onGround: Int): Int =
        if (ThemeContrast.ratio(letters, ground) >= 3) letters else onGround

    private fun better(first: Int, second: Int, background: Int) =
        if (ThemeContrast.ratio(first, background) >= ThemeContrast.ratio(second, background)) first else second
}
