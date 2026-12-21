// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * The group accent has to come out of the app's Material scheme rather than out of a hex literal,
 * or Material You stops working and the settings stop following the system theme.
 */
class SectionAccentTest {

    private val light = lightColorScheme()
    private val dark = darkColorScheme()

    @Test
    fun `each group gets a distinct colour`() {
        val colors = SettingsGroup.entries.map { accentFor(it, light) }
        assertEquals(colors.size, colors.toSet().size)
    }

    /**
     * A hardcoded hex would answer the same in both schemes. Reading the scheme is the whole
     * requirement, and this is what distinguishes the two without enumerating ColorScheme's
     * properties -- which cannot be done by reflection, Color being a value class.
     */
    @Test
    fun `every group's colour comes from the scheme, not a hardcoded hex`() {
        SettingsGroup.entries.forEach { group ->
            assertNotEquals(group.name, accentFor(group, light), accentFor(group, dark))
        }
    }

    @Test
    fun `the same scheme always gives the same colour`() {
        SettingsGroup.entries.forEach { group ->
            assertEquals(accentFor(group, light), accentFor(group, light))
        }
    }
}
