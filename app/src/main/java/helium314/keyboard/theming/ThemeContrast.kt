// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils

/**
 * The WCAG contrast check the theme editor warns with.
 *
 * Note this is *not* [helium314.keyboard.latin.utils.isGoodContrast], which upstream uses to
 * derive automatic colours. That one is Euclidean RGB distance
 * (`colorDistanceSquared(c1, c2) > 80 * 80`) and cannot express a contrast ratio at all — two
 * colours can sit far apart in RGB and still be unreadable, and vice versa. A ratio needs
 * relative luminance, which [ColorUtils.calculateContrast] computes.
 *
 * Because the two disagree by construction, this is used **only in the editor, on the theme being
 * edited**. Warning about upstream's built-in or Material You themes would be noise: their colours
 * cannot be edited, and `determineUserColor` picks them using `isGoodContrast`, so a WCAG warning
 * would contradict the derivation that produced them.
 */
object ThemeContrast {
    /** WCAG 2.1 AA for normal-size text. */
    const val MIN_RATIO = 4.5

    /** The contrast ratio between two opaque colours, from 1.0 (identical) to 21.0 (black on
     *  white). Symmetric: it is a property of the pair, not of which one is the text. */
    fun ratio(@ColorInt foreground: Int, @ColorInt background: Int): Double =
        ColorUtils.calculateContrast(opaque(foreground), opaque(background))

    fun passes(@ColorInt foreground: Int, @ColorInt background: Int): Boolean =
        ratio(foreground, background) >= MIN_RATIO

    /** [ColorUtils.calculateContrast] throws if the background is translucent, and a key colour
     *  can legitimately carry alpha, so both sides are forced opaque first. */
    @ColorInt
    private fun opaque(@ColorInt color: Int): Int = color or 0xFF000000.toInt()
}
