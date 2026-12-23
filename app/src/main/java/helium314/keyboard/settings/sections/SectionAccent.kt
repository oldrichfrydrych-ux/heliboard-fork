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

/**
 * How colourful each accent is asked to be, in OKLab chroma.
 *
 * A floor rather than a fixed value: a theme more colourful than this keeps its own, and a grey,
 * black or white one is lifted to it, because ten hues at no chroma are ten identical greys and
 * the feature then fails silently -- which looks exactly like it working.
 *
 * It is this high because the first attempt was not. Taking the primary's own chroma and flooring
 * it at 0.09 gave ten colours that cleared contrast and were, on the phone, muted enough that
 * Languages and Suggestions both read as one teal. Visible, and still not tellable apart, which is
 * the thing being fixed.
 */
private const val MIN_CHROMA = 0.16f

private const val MIN_LIGHTNESS = 0.08f
private const val MAX_LIGHTNESS = 0.94f
private const val LIGHTNESS_STEP = 0.02f

/** Enough halvings to land within a thousandth of the gamut boundary. */
private const val GAMUT_STEPS = 12

private const val DEG = (Math.PI / 180.0).toFloat()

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
 * container, which is not a dim icon but an absent one, while Suggestions sat at 7.28:1.
 *
 * Evenness is necessary and not sufficient, so the lightness is not the primary's own and not
 * merely the first one that clears contrast: it is the one, among those that clear it for every
 * section, at which the closest two of the ten are as far apart as they can be. See
 * [basisLightness]. One lightness for all ten, so they still read as one family.
 *
 * Pure, and takes the scheme rather than reading it from the composition, so that "comes from the
 * scheme and not a hex", "a person can see it" and "no two look alike" are all unit tests rather
 * than things to check by eye.
 */
fun accentFor(section: SettingsSection, scheme: ColorScheme): Color {
    val surface = scheme.surfaceContainer
    val (hue, chroma) = scheme.primary.hueAndChroma()
    val lightness = basisLightness(hue, chroma, surface)
    return colorAt(lightness, hue + section.hueShift, chroma, scheme.primary.alpha)
}

/**
 * The lightness the ten are drawn at: the most distinguishable one that every section can be seen
 * at.
 *
 * Contrast first, as a filter and not as a score -- 3:1 is a floor, and more of it buys nothing
 * once it is cleared. Among the lightnesses that clear it, the one chosen is the one where the
 * closest pair of the ten is furthest apart, which is the thing a person actually experiences:
 * rows they do not confuse.
 *
 * That second step is not decoration. sRGB holds much less chroma at some hues than others, so at
 * a badly chosen lightness two neighbouring hues both run into the edge of the gamut and converge
 * there -- a test caught the Toolbar and Feedback pair arriving 0.067 apart, both squeezed to a
 * dark orange with no blue left in it. Moving the whole set a little lighter or darker unsticks
 * them.
 *
 * If no lightness clears contrast for all ten -- a surface in the middle of the range, where
 * nothing is far enough from it -- the best available contrast wins instead, because an icon a
 * little too close to its background still beats one chosen for a rule it could not meet.
 */
private fun basisLightness(hue: Float, chroma: Float, surface: Color): Float {
    val hues = SettingsSections.all.map { hue + it.hueShift }
    val steps = generateSequence(MIN_LIGHTNESS) { it + LIGHTNESS_STEP }
        .takeWhile { it <= MAX_LIGHTNESS }
        .toList()

    fun worstContrast(l: Float) = hues.minOf { contrastAt(l, it, chroma, surface) }

    val visible = steps.filter { worstContrast(it) >= MIN_CONTRAST }
    if (visible.isEmpty()) return steps.maxByOrNull { worstContrast(it) } ?: MIN_LIGHTNESS
    return visible.maxByOrNull { l -> closestPair(l, hues, chroma) } ?: visible.first()
}

/** How far apart the nearest two of the ten are, at this lightness. */
private fun closestPair(lightness: Float, hues: List<Float>, chroma: Float): Float {
    val points = hues.map { labOf(lightness, it, chroma) }
    var closest = Float.MAX_VALUE
    points.indices.forEach { i ->
        (i + 1 until points.size).forEach { j ->
            val (a1, b1) = points[i]
            val (a2, b2) = points[j]
            closest = minOf(closest, hypot(a1 - a2, b1 - b2))
        }
    }
    return closest
}

/**
 * This colour's hue turned [degrees], held at [lightness], keeping its alpha.
 *
 * [surface] is not used in the arithmetic. It is a parameter so that no colour in this file can be
 * written without naming what it will be drawn on; which lightness satisfies it is decided in
 * [basisLightness].
 */
internal fun Color.accentHue(degrees: Float, @Suppress("UNUSED_PARAMETER") surface: Color, lightness: Float): Color {
    val (hue, chroma) = hueAndChroma()
    return colorAt(lightness, hue + degrees, chroma, alpha)
}

/** Perceived lightness, OKLab's L: 0 is black, 1 is white, and 0.5 really does look halfway. */
internal fun Color.perceivedLightness(): Float = toOklab().first

/**
 * How far apart two colours look, as a straight line through OKLab.
 *
 * Roughly perceptually uniform, so one threshold means the same thing for two greens as for a
 * green and a blue -- which is the comparison that matters here, since the ten sit on one wheel.
 */
internal fun Color.perceptualDistanceTo(other: Color): Float {
    val (l1, a1, b1) = toOklab()
    val (l2, a2, b2) = other.toOklab()
    return hypot(hypot(l1 - l2, a1 - a2), b1 - b2)
}

/** WCAG's contrast ratio, 1.0 for two identical colours and 21.0 for black on white. */
internal fun contrastRatio(a: Color, b: Color): Float {
    val hi = maxOf(a.relativeLuminance(), b.relativeLuminance())
    val lo = minOf(a.relativeLuminance(), b.relativeLuminance())
    return (hi + 0.05f) / (lo + 0.05f)
}

private fun contrastAt(lightness: Float, hue: Float, chroma: Float, surface: Color): Float =
    contrastRatio(colorAt(lightness, hue, chroma, 1f), surface)

// --- the colour space ---

/** (hue in degrees, chroma), with the chroma floor already applied. */
private fun Color.hueAndChroma(): Pair<Float, Float> {
    val (_, a, b) = toOklab()
    val hue = atan2(b, a) / DEG
    return ((hue % 360f + 360f) % 360f) to hypot(a, b).coerceAtLeast(MIN_CHROMA)
}

/** The OKLab (a, b) a colour would have at this lightness, after the gamut has had its say. */
private fun labOf(lightness: Float, hue: Float, chroma: Float): Pair<Float, Float> {
    val turned = ((hue % 360f + 360f) % 360f)
    val fitted = fitToGamut(lightness, turned, chroma)
    return (fitted * cos(turned * DEG)) to (fitted * sin(turned * DEG))
}

private fun colorAt(lightness: Float, hue: Float, chroma: Float, alpha: Float): Color {
    val turned = ((hue % 360f + 360f) % 360f)
    val (r, g, b) = linearRgb(lightness, fitToGamut(lightness, turned, chroma), turned)
    return Color(
        red = delinearise(r).coerceIn(0f, 1f),
        green = delinearise(g).coerceIn(0f, 1f),
        blue = delinearise(b).coerceIn(0f, 1f),
        alpha = alpha,
    )
}

/**
 * The most chroma up to [want] that sRGB can hold at this lightness and hue.
 *
 * Most of the wheel at a given lightness is outside sRGB, so asking for [MIN_CHROMA] at every hue
 * asks for colours that do not exist. Clamping the three channels is the cheap way out and it is
 * the wrong one: it slides the hue towards whichever channel survived the clamp, so two sections
 * that should be 36 degrees apart arrive closer -- the one thing these colours exist to avoid.
 * Halving the chroma keeps the hue exactly and spends only colourfulness, on the hues that cannot
 * carry it anyway.
 */
private fun fitToGamut(lightness: Float, hue: Float, want: Float): Float {
    if (inGamut(linearRgb(lightness, want, hue))) return want
    var fits = 0f
    var tooMuch = want
    repeat(GAMUT_STEPS) {
        val mid = (fits + tooMuch) / 2f
        if (inGamut(linearRgb(lightness, mid, hue))) fits = mid else tooMuch = mid
    }
    return fits
}

private fun inGamut(rgb: Triple<Float, Float, Float>): Boolean {
    val slack = 0.0005f
    return rgb.toList().all { it >= -slack && it <= 1f + slack }
}

private fun linearRgb(lightness: Float, chroma: Float, hue: Float): Triple<Float, Float, Float> {
    val a = chroma * cos(hue * DEG)
    val bb = chroma * sin(hue * DEG)
    val l = cube(lightness + 0.3963377774f * a + 0.2158037573f * bb)
    val m = cube(lightness - 0.1055613458f * a - 0.0638541728f * bb)
    val s = cube(lightness - 0.0894841775f * a - 1.2914855480f * bb)
    return Triple(
        4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s,
        -1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s,
        -0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s,
    )
}

/** (lightness, a, b). */
private fun Color.toOklab(): Triple<Float, Float, Float> {
    val r = linearise(red); val g = linearise(green); val b = linearise(blue)
    val l = croot(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
    val m = croot(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
    val s = croot(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
    return Triple(
        0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s,
        1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s,
        0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s,
    )
}

private fun Color.relativeLuminance(): Float =
    0.2126f * linearise(red) + 0.7152f * linearise(green) + 0.0722f * linearise(blue)

private fun linearise(c: Float): Float =
    if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

private fun delinearise(c: Float): Float =
    if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f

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
 * bar changed colour a whole transition early, in both directions. Invisible while the leaving
 * screen slid off, obvious once it started receding in place instead.
 *
 * `null` is the default and means "draw the title exactly as upstream does", which is what the
 * many destinations that are not sections get: a dictionary, a subtype, a colour picker, the debug
 * screen. A colour default would paint all of those with an accent belonging to no section.
 */
val LocalSectionAccent: ProvidableCompositionLocal<Color?> = compositionLocalOf { null }
