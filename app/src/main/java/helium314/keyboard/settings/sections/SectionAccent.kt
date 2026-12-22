// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** WCAG 1.4.11's floor for a graphical object, which is what these icons are. */
internal const val MIN_CONTRAST = 3.0f

/** Below this there is no hue to rotate. See [accentHue]. */
private const val MIN_CHROMA = 0.09f

/** How far the search for a shared lightness steps, and how far it may go. */
private const val LIGHTNESS_STEP = 0.004f
private const val MIN_LIGHTNESS = 0.05f
private const val MAX_LIGHTNESS = 0.95f

/**
 * The colour that marks a section, derived from the app's Material scheme.
 *
 * Derived rather than written down, so Material You keeps working and the settings follow the
 * system theme like the rest of the app: the hue is the theme's own primary turned by the
 * section's [SettingsSection.hueShift].
 *
 * The unit used to be the group, which gave four colours to ten rows and left the three rows of a
 * group looking identical. The section is the unit the reader tells apart.
 *
 * **The turning happens in OKLab, not HSL, and that is the whole point of this file.** HSL
 * lightness is not perceived lightness: at one fixed HSL L the yellow-green arc of the wheel is
 * far brighter than the blue-violet arc. Rotating there gave ten colours whose visibility swung
 * wildly -- measured on the fork's own default accent, Clipboard landed at 1.22:1 on a near-white
 * container, which is not a dim icon but an absent one, while Suggestions sat at 7.28:1. OKLab's
 * L really is perceived lightness, so ten hues at one L look equally present, and 36 degrees of
 * its hue is much closer to a constant amount of difference than 36 degrees of HSL's.
 *
 * That evenness is necessary and not sufficient: a theme whose primary is white gives ten equally
 * pale colours on a pale container. So the lightness is not the primary's own -- it is the one
 * nearest the primary's at which **every** section clears [MIN_CONTRAST] against the surface they
 * are drawn on. One lightness for all ten, chosen for the worst of them, which is why they still
 * read as one family.
 *
 * Pure, and takes the scheme rather than reading it from the composition, so that both "comes from
 * the scheme and not a hex" and "a person can see it" are unit tests rather than things to check
 * by eye.
 */
fun accentFor(section: SettingsSection, scheme: ColorScheme): Color {
    val surface = scheme.surfaceContainer
    return scheme.primary.accentHue(section.hueShift, surface, sharedLightness(scheme.primary, surface))
}

/**
 * The lightness at which all ten sections clear [MIN_CONTRAST] against [surface], nearest to the
 * one [primary] already has.
 *
 * Walks away from the surface -- darker on a light surface, lighter on a dark one -- because that
 * is the only direction contrast improves. Deliberately *not* pulled towards the middle: a dark
 * scheme's primary is light on purpose so it reads against a dark surface, and centring it would
 * throw away the contrast the scheme chose. The walk stops at the first lightness that works, so
 * on a well-formed scheme it barely moves.
 *
 * If it reaches the end without satisfying every hue, it returns the end: a theme that extreme has
 * no answer, and the nearest thing to one is better than the colour the walk started from.
 */
private fun sharedLightness(primary: Color, surface: Color): Float {
    val shifts = SettingsSections.all.map { it.hueShift }
    val darken = surface.relativeLuminance() > 0.18f
    var lightness = primary.perceivedLightness().coerceIn(MIN_LIGHTNESS, MAX_LIGHTNESS)
    while (lightness in MIN_LIGHTNESS..MAX_LIGHTNESS) {
        val worst = shifts.minOf { contrastRatio(primary.accentHue(it, surface, lightness), surface) }
        if (worst >= MIN_CONTRAST) return lightness
        lightness += if (darken) -LIGHTNESS_STEP else LIGHTNESS_STEP
    }
    return if (darken) MIN_LIGHTNESS else MAX_LIGHTNESS
}

/**
 * This colour's hue turned [degrees], held at [lightness], keeping its alpha.
 *
 * [surface] is unused in the maths and present so that every colour this file produces is written
 * in terms of what it will be drawn on; the lightness that satisfies it is chosen in
 * [sharedLightness].
 *
 * Chroma has a floor. On a grey, black or white primary there is no hue to turn, so without it the
 * ten sections come back the same colour and the feature fails silently -- which looks exactly
 * like it working.
 */
internal fun Color.accentHue(degrees: Float, @Suppress("UNUSED_PARAMETER") surface: Color, lightness: Float): Color {
    val (_, chroma, hue) = toOklch()
    val turned = ((hue + degrees) % 360f + 360f) % 360f
    return oklchToColor(lightness, chroma.coerceAtLeast(MIN_CHROMA), turned, alpha)
}

/** Perceived lightness, OKLab's L: 0 is black, 1 is white, and 0.5 really does look halfway. */
internal fun Color.perceivedLightness(): Float = toOklch().first

/**
 * How far apart two colours look, as a straight line through OKLab.
 *
 * Roughly perceptually uniform, so one threshold means the same thing for two greens as for a
 * green and a blue -- which is the comparison that matters here, since the ten sit on one wheel.
 */
internal fun Color.perceptualDistanceTo(other: Color): Float {
    val (l1, c1, h1) = toOklch()
    val (l2, c2, h2) = other.toOklch()
    val a1 = c1 * cos(h1 * DEG); val b1 = c1 * sin(h1 * DEG)
    val a2 = c2 * cos(h2 * DEG); val b2 = c2 * sin(h2 * DEG)
    return hypot(hypot(l1 - l2, a1 - a2), b1 - b2)
}

/** WCAG's contrast ratio, 1.0 for two identical colours and 21.0 for black on white. */
internal fun contrastRatio(a: Color, b: Color): Float {
    val la = a.relativeLuminance()
    val lb = b.relativeLuminance()
    val hi = maxOf(la, lb)
    val lo = minOf(la, lb)
    return (hi + 0.05f) / (lo + 0.05f)
}

private const val DEG = (Math.PI / 180.0).toFloat()

private fun Color.relativeLuminance(): Float =
    0.2126f * linearise(red) + 0.7152f * linearise(green) + 0.0722f * linearise(blue)

private fun linearise(c: Float): Float =
    if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

private fun delinearise(c: Float): Float =
    if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f

/** (lightness, chroma, hue in degrees). */
private fun Color.toOklch(): Triple<Float, Float, Float> {
    val r = linearise(red); val g = linearise(green); val b = linearise(blue)
    val l = croot(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
    val m = croot(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
    val s = croot(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
    val lightness = 0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s
    val a = 1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s
    val bb = 0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s
    val hue = atan2(bb, a) / DEG
    return Triple(lightness, hypot(a, bb), (hue % 360f + 360f) % 360f)
}

/**
 * Back to sRGB, clamping each channel.
 *
 * A clamp is a crude way out of gamut and can shift the hue slightly at the extremes. At the
 * chroma this file uses it is not reachable by any scheme a person can set, and the alternative --
 * reducing chroma until the colour fits -- would undo the one thing the chroma floor is for.
 */
private fun oklchToColor(lightness: Float, chroma: Float, hue: Float, alpha: Float): Color {
    val a = chroma * cos(hue * DEG)
    val bb = chroma * sin(hue * DEG)
    val l = cube(lightness + 0.3963377774f * a + 0.2158037573f * bb)
    val m = cube(lightness - 0.1055613458f * a - 0.0638541728f * bb)
    val s = cube(lightness - 0.0894841775f * a - 1.2914855480f * bb)
    return Color(
        red = delinearise(4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s).coerceIn(0f, 1f),
        green = delinearise(-1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s).coerceIn(0f, 1f),
        blue = delinearise(-0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s).coerceIn(0f, 1f),
        alpha = alpha,
    )
}

/**
 * Cube root, for the three cone responses on the way into OKLab.
 *
 * Written out rather than taken from `kotlin.math.cbrt`, which is not guaranteed for `Float` on
 * every toolchain this builds with. The inputs are linear light through all-positive coefficients,
 * so they are never negative and `pow` is safe here.
 */
private fun croot(x: Float): Float = x.coerceAtLeast(0f).pow(1f / 3f)

/** Cube, the way back out. Unlike [croot] this one does meet negative values. */
private fun cube(x: Float): Float = x * x * x

/**
 * The accent of the section the user is looking at, or `null` where there is none.
 *
 * Provided per destination, not once for the whole [helium314.keyboard.settings.SettingsNavHost]:
 * a single value taken from the live route is read by both screens inside the transition, so the
 * bar changed colour a whole transition early -- visibly, once the leaving screen stopped sliding
 * off and started receding in place.
 *
 * `null` is the default and means "draw the title exactly as upstream does", which is what the
 * many screens that are not sections get: a dictionary, a subtype, a colour picker, the debug
 * screen. A colour default would paint all of those with an accent belonging to no section.
 */
val LocalSectionAccent: ProvidableCompositionLocal<Color?> = compositionLocalOf { null }
