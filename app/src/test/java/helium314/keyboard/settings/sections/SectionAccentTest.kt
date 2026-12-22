// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The section accent has to come out of the app's Material scheme rather than out of a hex
 * literal, or Material You stops working and the settings stop following the system theme.
 *
 * It also has to survive the themes a scheme can actually hold. A user's seed colour can be grey,
 * black or white, and on any of those a naive hue rotation returns the input ten times over and
 * the whole feature silently does nothing -- which looks exactly like it working, until you notice
 * every icon is the same.
 */
class SectionAccentTest {

    private val light = lightColorScheme()
    private val dark = darkColorScheme()

    /** HSL lightness, the half-sum of the extreme channels. */
    private fun lightnessOf(color: Color): Float {
        val hi = max(color.red, max(color.green, color.blue))
        val lo = min(color.red, min(color.green, color.blue))
        return (hi + lo) / 2f
    }

    private fun assertSameColor(expected: Color, actual: Color, message: String) {
        val tolerance = 1f / 255f
        assertTrue(
            "$message: expected $expected, was $actual",
            abs(expected.red - actual.red) <= tolerance &&
                abs(expected.green - actual.green) <= tolerance &&
                abs(expected.blue - actual.blue) <= tolerance,
        )
    }

    @Test
    fun `each section gets a distinct colour`() {
        val colors = SettingsSections.all.map { accentFor(it, light) }
        assertEquals(colors.size, colors.toSet().size)
    }

    @Test
    fun `no two sections share a hue shift`() {
        val shifts = SettingsSections.all.map { it.hueShift }
        assertEquals(shifts.size, shifts.toSet().size)
    }

    @Test
    fun `every hue shift is in range`() {
        SettingsSections.all.forEach { section ->
            assertTrue(
                "${section.route} has shift ${section.hueShift}",
                section.hueShift >= 0f && section.hueShift < 360f,
            )
        }
    }

    /**
     * A hardcoded hex would answer the same in both schemes. Reading the scheme is the whole
     * requirement, and this is what distinguishes the two without enumerating ColorScheme's
     * properties -- which cannot be done by reflection, Color being a value class.
     */
    @Test
    fun `a section's colour comes from the scheme, not a hardcoded hex`() {
        SettingsSections.all.forEach { section ->
            assertNotEquals(section.route, accentFor(section, light), accentFor(section, dark))
        }
    }

    @Test
    fun `the same scheme always gives the same colour`() {
        SettingsSections.all.forEach { section ->
            assertEquals(accentFor(section, light), accentFor(section, light))
        }
    }

    @Test
    fun `a near-grey primary still gives distinct colours`() {
        val grey = lightColorScheme(primary = Color(0xFF808080))
        val colors = SettingsSections.all.map { accentFor(it, grey) }
        assertEquals(colors.size, colors.toSet().size)
    }

    @Test
    fun `a black primary still gives distinct colours`() {
        val black = lightColorScheme(primary = Color.Black)
        val colors = SettingsSections.all.map { accentFor(it, black) }
        assertEquals(colors.size, colors.toSet().size)
    }

    @Test
    fun `a white primary still gives distinct colours`() {
        val white = lightColorScheme(primary = Color.White)
        val colors = SettingsSections.all.map { accentFor(it, white) }
        assertEquals(colors.size, colors.toSet().size)
    }

    @Test
    fun `shifting hue by 360 degrees returns the same colour`() {
        val blue = Color(0xFF3366CC)
        assertSameColor(blue, blue.shiftHue(360f), "a full turn is no turn")
    }

    @Test
    fun `shifting hue past 360 degrees wraps`() {
        val blue = Color(0xFF3366CC)
        assertSameColor(blue.shiftHue(40f), blue.shiftHue(400f), "400 degrees is 40 degrees")
    }

    /**
     * A dark scheme's primary is deliberately LIGHT, so that it reads against a dark surface.
     * Pulling lightness towards the middle to "keep contrast" would darken every icon in dark mode
     * and throw away the contrast the scheme already chose. Only the degenerate ends are clamped,
     * and a real scheme never sits at them.
     */
    @Test
    fun `a default primary keeps its lightness in both schemes`() {
        listOf("light" to light, "dark" to dark).forEach { (name, scheme) ->
            val want = lightnessOf(scheme.primary)
            SettingsSections.all.forEach { section ->
                val got = lightnessOf(accentFor(section, scheme))
                assertTrue(
                    "$name ${section.route}: lightness $got, scheme's primary is $want",
                    abs(got - want) <= 0.02f,
                )
            }
        }
    }
}
