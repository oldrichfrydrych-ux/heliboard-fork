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
