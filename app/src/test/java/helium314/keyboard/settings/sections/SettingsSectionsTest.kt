// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import helium314.keyboard.latin.R
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.screens.gesturedata.END_DATE_EPOCH_MILLIS
import helium314.keyboard.settings.screens.gesturedata.TWO_WEEKS_IN_MILLIS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * The gesture-data row's second condition, which the move off the home screen dropped.
 *
 * The old row required `JniUtils.sHaveGestureLib` as well as the date, and
 * `GestureAvailability`'s own KDoc says why that is not optional: the NLnet project collects data
 * about the closed library specifically, so offering to contribute it on a build that does not
 * have the library asks the user for something nobody can use.
 */
class GestureDataRowGateTest {

    @Test
    fun `the library is required, not only the date`() {
        assertTrue(showGestureDataRow(END_DATE_EPOCH_MILLIS - 1, haveGestureLib = true))
        assertFalse(showGestureDataRow(END_DATE_EPOCH_MILLIS - 1, haveGestureLib = false))
    }

    @Test
    fun `the date is required, not only the library`() {
        assertFalse(
            showGestureDataRow(END_DATE_EPOCH_MILLIS + TWO_WEEKS_IN_MILLIS + 1, haveGestureLib = true)
        )
    }
}
