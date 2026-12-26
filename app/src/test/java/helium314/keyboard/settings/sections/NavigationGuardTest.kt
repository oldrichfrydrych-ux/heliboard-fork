// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import helium314.keyboard.settings.SettingsDestination
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The guard in `SettingsNavHost` asks whether the wanted page is the one already shown.
 *
 * It used to compare "app_profile/mail" with the pattern "app_profile/{app}", which are never equal,
 * so a page with an argument was opened two or three times over and Back took as many presses.
 *
 * The comparison is tested and not the whole NavHost, because with the defect that opens pages
 * until the memory runs out.
 */
class NavigationGuardTest {
    private fun shown(route: String?, vararg arguments: Pair<String, String>) =
        SettingsDestination.shown(route) { arguments.toMap()[it] }

    @Test fun `a page with an argument is recognised`() {
        assertEquals(
            SettingsDestination.AppProfile + "com.example",
            shown(SettingsDestination.AppProfile + "{app}", "app" to "com.example"),
        )
    }

    @Test fun `the same page for another argument is another page`() {
        assertEquals("colors/Ink", shown("colors/{theme}", "theme" to "Ink"))
    }

    @Test fun `characters special to a replacement are kept`() {
        val subtype = "cs§KeyboardLayoutSet=MAIN:qwertz\$1\\"
        assertEquals("subtype/$subtype", shown("subtype/{subtype}", "subtype" to subtype))
    }

    @Test fun `a page without an argument is its route`() {
        assertEquals("app_themes", shown("app_themes"))
        assertEquals("personal_dictionary/", shown("personal_dictionary/{locale}"))
        assertNull(shown(null))
    }
}
