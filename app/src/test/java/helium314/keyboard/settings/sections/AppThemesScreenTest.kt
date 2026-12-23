// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.settings.SettingsContainer
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.SettingsWithoutKey

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Per-app themes is the thing Olda went looking for and could not find. It was four levels down
 * inside a dialog, and `SettingsContainer.filter` never sees inside a dialog, so typing its name
 * found nothing either. These tests pin the two halves of the fix: it is a screen, and the search
 * box knows about it.
 */
@RunWith(RobolectricTestRunner::class)
class AppThemesScreenTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `the per-app themes row is registered, so search can reach it`() {
        assertNotNull(SettingsContainer(ctx)[SettingsWithoutKey.APP_THEMES])
    }

    @Test
    fun `typing part of its name finds it`() {
        val hits = SettingsContainer(ctx).filter("per app")
        assertTrue(
            "filter(\"per app\") found ${hits.map { it.key }}",
            hits.any { it.key == SettingsWithoutKey.APP_THEMES },
        )
    }

    /** A row that is registered but navigates nowhere is worse than no row. */
    @Test
    fun `it has a destination of its own`() {
        assertTrue(SettingsDestination.AppThemes.isNotBlank())
        assertTrue(SettingsDestination.AppThemes != SettingsDestination.Theming)
    }
}

/**
 * Registered is not the same as reachable.
 *
 * Per-app themes was registered as a `Setting`, which made the search box find it, and rendered on
 * no screen at all -- so someone who browses had to go Settings -> Appearance -> Theming -> Theme
 * per app, one tap *further* than before this redesign, for the single feature whose unfindability
 * started the work. The design doc asks for both halves: "registered as a Setting so search reaches
 * it, reached from a visible row in Vzhled a motivy".
 */
class AppearanceThemeItemsTest {

    @Test
    fun `both the theme editor and per-app themes are rows on the appearance screen`() {
        val keys = appearanceThemeItems().filterIsInstance<String>()
        assertTrue("$keys", SettingsWithoutKey.SCREEN_THEMING in keys)
        assertTrue("$keys", SettingsWithoutKey.APP_THEMES in keys)
    }

    /** Per-app themes is one level down from the theme it narrows, so it comes after it. */
    @Test
    fun `per-app themes comes after the theme editor`() {
        val keys = appearanceThemeItems().filterIsInstance<String>()
        assertTrue(keys.indexOf(SettingsWithoutKey.APP_THEMES) > keys.indexOf(SettingsWithoutKey.SCREEN_THEMING))
    }
}
