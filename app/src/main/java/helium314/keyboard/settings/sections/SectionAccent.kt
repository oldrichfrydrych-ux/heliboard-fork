// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Below this, a hue rotation has nothing to rotate. See [shiftHue]. */
private const val MIN_SATURATION = 0.35f

/** The ends where lightness swallows hue. See [shiftHue]. */
private const val MIN_LIGHTNESS = 0.1f
private const val MAX_LIGHTNESS = 0.9f

/**
 * The colour that marks a section, read out of the app's Material scheme.
 *
 * Derived rather than written down, so Material You keeps working and the settings keep following
 * the system theme the way the rest of the app does: the hue is the theme's own primary turned by
 * the section's [SettingsSection.hueShift], and saturation and lightness are the theme's.
 *
 * The unit used to be the group, which gave four colours to ten rows and left the three rows of a
 * group looking identical. The section is the unit the reader actually tells apart.
 *
 * Pure, and takes the scheme rather than reading it from the composition, so that "comes from the
 * scheme and not from a hex" is a unit test rather than something to check by eye.
 */
fun accentFor(section: SettingsSection, scheme: ColorScheme): Color =
    scheme.primary.shiftHue(section.hueShift)

/**
 * This colour turned [degrees] around the colour wheel, keeping its alpha.
 *
 * Written here in plain Kotlin rather than taken from `androidx.core.graphics.ColorUtils`, which
 * would do the same conversion but reaches into `android.graphics.Color`: that is not available to
 * a plain JVM unit test, and forcing the accent test into Robolectric to get it would weaken the
 * one test that pins "the colour comes from the scheme".
 *
 * Two clamps, both for themes that make a hue rotation meaningless rather than for taste:
 *
 * - Saturation has a floor. On a grey, black or white primary there is no hue to turn, so without
 *   it the ten sections come back the same colour and the feature fails silently -- which looks
 *   exactly like it working.
 * - Lightness is held off the two ends, where every hue collapses to the same black or white.
 *   It is *not* pulled towards the middle: a dark scheme's primary is deliberately light so that
 *   it reads against a dark surface, and darkening it would throw away the contrast the scheme
 *   chose. A real scheme never reaches these ends; only a degenerate one does.
 */
internal fun Color.shiftHue(degrees: Float): Color {
    val hi = max(red, max(green, blue))
    val lo = min(red, min(green, blue))
    val lightness = ((hi + lo) / 2f).coerceIn(MIN_LIGHTNESS, MAX_LIGHTNESS)
    val chroma = hi - lo

    val hue = when {
        chroma == 0f -> 0f
        hi == red -> 60f * (((green - blue) / chroma) % 6f)
        hi == green -> 60f * (((blue - red) / chroma) + 2f)
        else -> 60f * (((red - green) / chroma) + 4f)
    }
    val saturation = if (chroma == 0f) 0f
        else (chroma / (1f - abs(2f * lightness - 1f))).coerceIn(0f, 1f)

    return hslToRgb(
        hue = ((hue + degrees) % 360f + 360f) % 360f,
        saturation = max(saturation, MIN_SATURATION),
        lightness = lightness,
        alpha = alpha,
    )
}

private fun hslToRgb(hue: Float, saturation: Float, lightness: Float, alpha: Float): Color {
    val chroma = (1f - abs(2f * lightness - 1f)) * saturation
    val sector = hue / 60f
    val second = chroma * (1f - abs(sector % 2f - 1f))
    val (r, g, b) = when (sector.toInt()) {
        0 -> Triple(chroma, second, 0f)
        1 -> Triple(second, chroma, 0f)
        2 -> Triple(0f, chroma, second)
        3 -> Triple(0f, second, chroma)
        4 -> Triple(second, 0f, chroma)
        else -> Triple(chroma, 0f, second)
    }
    val lift = lightness - chroma / 2f
    return Color(
        red = (r + lift).coerceIn(0f, 1f),
        green = (g + lift).coerceIn(0f, 1f),
        blue = (b + lift).coerceIn(0f, 1f),
        alpha = alpha,
    )
}

/**
 * The accent of the section the user came through, or `null` where there is none.
 *
 * `null` is the default and it means "draw the title exactly as upstream does", which is what the
 * many screens that are not sections get: a dictionary, a subtype, a colour picker, the debug
 * screen. It is also what every screen gets for the one frame before the navigation back stack
 * resolves. A colour default would paint all of those with an accent belonging to no section the
 * user ever touched.
 *
 * It is not, as an earlier version of this comment claimed, what the expander gets when the
 * keyboard opens settings straight onto it to hand clipboard text over: the expander is one of the
 * ten sections, so it is given its colour on that path too.
 */
val LocalSectionAccent: ProvidableCompositionLocal<Color?> = compositionLocalOf { null }
