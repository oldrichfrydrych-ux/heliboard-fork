// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * What colour each section's icon comes out, and whether a person can see it.
 *
 * A plain JVM test, not a Robolectric one: [lightColorScheme] and Compose's [Color] are both pure
 * Kotlin, and keeping it that way is what lets "the colour comes from the scheme, not from a hex"
 * be an assertion rather than a convention.
 *
 * The contrast tests here are the ones that matter. An earlier version of this file asserted only
 * that the ten colours were *different from each other*, which they always are once the hue shifts
 * differ -- and a review found that with the fork's own default accent the Clipboard icon came out
 * at 1.22:1 on a near-white container, which is not a low-contrast icon but an absent one. Numeric
 * distinctness is not visibility, so every test below that says "distinct" is paired with one that
 * says "visible".
 */
class SectionAccentTest {

    private val light = lightColorScheme()
    private val dark = darkColorScheme()

    /** What the fork ships as its own accent when the device has no dynamic colour. */
    private val forkDefault = Color(0xFF1A73E8)

    private fun accents(scheme: ColorScheme) = SettingsSections.all.map { accentFor(it, scheme) }

    private fun assertAllVisible(scheme: ColorScheme, message: String) {
        SettingsSections.all.forEach { section ->
            val accent = accentFor(section, scheme)
            val ratio = contrastRatio(accent, scheme.surfaceContainer)
            assertTrue(
                "$message: ${section.route} came out $accent at %.2f:1 on ${scheme.surfaceContainer}"
                    .format(ratio),
                ratio >= MIN_CONTRAST,
            )
        }
    }

    // --- visibility: the defect the review found, in each theme a person can actually reach ---

    @Test
    fun `every section is visible on the light container`() {
        assertAllVisible(light, "default light scheme")
    }

    @Test
    fun `every section is visible on the dark container`() {
        assertAllVisible(dark, "default dark scheme")
    }

    @Test
    fun `every section is visible with the fork's own default accent`() {
        assertAllVisible(light.copy(primary = forkDefault), "fork default accent, light")
        assertAllVisible(dark.copy(primary = forkDefault), "fork default accent, dark")
    }

    @Test
    fun `a white primary still gives visible colours`() {
        assertAllVisible(light.copy(primary = Color.White), "white primary")
    }

    @Test
    fun `a black primary still gives visible colours`() {
        assertAllVisible(dark.copy(primary = Color.Black), "black primary")
    }

    @Test
    fun `a near-grey primary still gives visible colours`() {
        assertAllVisible(light.copy(primary = Color(0xFF808080)), "grey primary")
    }

    @Test
    fun `a near-black surface still gives visible colours`() {
        assertAllVisible(dark.copy(surfaceContainer = Color(0xFF0A0A0A)), "near-black container")
    }

    // --- evenness: why the ten no longer swing from blinding to invisible ---

    @Test
    fun `the ten share a perceived lightness`() {
        val lightnesses = accents(light).map { it.perceivedLightness() }
        val spread = lightnesses.max() - lightnesses.min()
        assertTrue(
            "the ten accents should sit at one perceived lightness, spread was $spread",
            spread <= 0.06f,
        )
    }

    @Test
    fun `no two sections are perceptually close`() {
        val all = accents(light)
        SettingsSections.all.indices.forEach { i ->
            (i + 1 until all.size).forEach { j ->
                val distance = all[i].perceptualDistanceTo(all[j])
                // 0.03 was the first threshold here and it was far too lax: it passed a build
                // whose ten accents cleared contrast but came out muted enough that, on the
                // phone, Languages and Suggestions both read as one teal.
                //
                // 0.06 is not a target, it is a measured bound. Ten hues evenly spaced on one
                // wheel sit 2*C*sin(18 degrees) apart, so clearing 0.08 would need chroma 0.13 at
                // every one of them -- and sRGB does not hold that much in the cyan and yellow
                // arcs at any single lightness. With the lightness chosen to maximise exactly
                // this quantity, the closest pair lands near 0.067. The honest statement is that
                // the ten are reliably different and the nearest two are not unmistakable; a
                // threshold above what the gamut allows would only be a test tuned to fail.
                assertTrue(
                    "${SettingsSections.all[i].route} and ${SettingsSections.all[j].route} are " +
                        "only $distance apart (${all[i]} vs ${all[j]})",
                    distance >= 0.06f,
                )
            }
        }
    }

    // --- the properties the first version of this file pinned, which still hold ---

    @Test
    fun `each section gets a distinct colour`() {
        val all = accents(light)
        assertEquals("all ten should differ", all.size, all.toSet().size)
    }

    @Test
    fun `no two sections share a hue shift`() {
        val shifts = SettingsSections.all.map { it.hueShift }
        assertEquals("a duplicate shift would collide two sections", shifts.size, shifts.toSet().size)
    }

    @Test
    fun `every hue shift is in range`() {
        SettingsSections.all.forEach {
            assertTrue("${it.route} has shift ${it.hueShift}", it.hueShift >= 0f && it.hueShift < 360f)
        }
    }

    @Test
    fun `a section's colour comes from the scheme, not a hardcoded hex`() {
        val one = accentFor(SettingsSections.all.first(), light.copy(primary = Color(0xFF3366CC)))
        val other = accentFor(SettingsSections.all.first(), light.copy(primary = Color(0xFFCC6633)))
        assertTrue("changing the scheme's primary must change the accent", one != other)
    }

    @Test
    fun `the same scheme always gives the same colour`() {
        assertEquals(accents(light), accents(light))
    }

    @Test
    fun `shifting hue by 360 degrees returns the same colour`() {
        val base = Color(0xFF3366CC)
        val surface = light.surfaceContainer
        assertSameColor(
            base.accentHue(0f, surface, 0.5f),
            base.accentHue(360f, surface, 0.5f),
            "a full turn should land where it started",
        )
    }

    @Test
    fun `shifting hue past 360 degrees wraps`() {
        val base = Color(0xFF3366CC)
        val surface = light.surfaceContainer
        assertSameColor(
            base.accentHue(40f, surface, 0.5f),
            base.accentHue(400f, surface, 0.5f),
            "400 degrees is 40 degrees",
        )
    }

    @Test
    fun `a negative intermediate hue wraps rather than going out of range`() {
        // Magenta's hue sits where the arithmetic produces a negative intermediate.
        val magenta = Color(0xFFFF0080)
        val surface = light.surfaceContainer
        assertSameColor(
            magenta.accentHue(0f, surface, 0.5f),
            magenta.accentHue(720f, surface, 0.5f),
            "two full turns should land where it started",
        )
    }

    private fun assertSameColor(expected: Color, actual: Color, message: String) {
        val tolerance = 2f / 255f
        assertTrue(
            "$message: expected $expected, was $actual",
            abs(expected.red - actual.red) <= tolerance &&
                abs(expected.green - actual.green) <= tolerance &&
                abs(expected.blue - actual.blue) <= tolerance,
        )
    }
}
