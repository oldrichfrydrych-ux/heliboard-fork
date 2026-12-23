// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import helium314.keyboard.settings.SettingsDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The home screen is the only way into most of the settings, so a section with no destination, or
 * a destination nothing points at, is a part of the app nobody can get to.
 */
class RouteReachabilityTest {

    /**
     * "Preferences" held twenty-seven settings under a name that, inside settings, means
     * "settings". It is split across three screens now and the route is gone; leaving it in place
     * would leave a screen reachable by search and by nothing else.
     */
    @Test
    fun `the Preferences route is gone`() {
        val names = SettingsDestination::class.java.declaredFields.map { it.name }
        assertTrue("SettingsDestination still declares $names", "Preferences" !in names)
    }

    @Test
    fun `every group has at least one section`() {
        val covered = SettingsSections.all.map { it.group }.toSet()
        assertEquals(SettingsGroup.entries.toSet(), covered)
    }

    /** Two sections on one route would mean one of them can never be told apart from the other. */
    @Test
    fun `each section has a route of its own`() {
        val routes = SettingsSections.all.map { it.route }
        assertEquals(routes.size, routes.toSet().size)
    }
}
