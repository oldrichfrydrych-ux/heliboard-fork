// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import helium314.keyboard.latin.R
import helium314.keyboard.settings.SettingsDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The home screen's rows are data, not thirteen hand-written calls, so the two acceptance
 * criteria the design could otherwise only check by eye -- no repeated icon, no route that
 * leads nowhere -- are assertions here instead.
 */
class SettingsSectionsTest {

    @Test
    fun `no icon is used twice`() {
        val icons = SettingsSections.all.map { it.iconRes }
        assertEquals(icons.size, icons.toSet().size)
    }

    @Test
    fun `no route is used twice`() {
        val routes = SettingsSections.all.map { it.route }
        assertEquals(routes.size, routes.toSet().size)
    }

    @Test
    fun `every route is a SettingsDestination constant`() {
        val known = SettingsDestination::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { it.isAccessible = true; it.get(SettingsDestination) as String }
            .toSet()
        SettingsSections.all.forEach { assertTrue(it.route, it.route in known) }
    }

    @Test
    fun `groups appear in order and none is empty`() {
        val order = SettingsSections.all.map { it.group }.distinct()
        assertEquals(SettingsGroup.entries.toList(), order)
    }

    @Test
    fun `there are ten sections`() {
        assertEquals(10, SettingsSections.all.size)
    }

    @Test
    fun `no section uses the placeholder drawable`() {
        assertTrue(SettingsSections.all.none { it.iconRes == R.drawable.ic_settings_default })
    }
}
