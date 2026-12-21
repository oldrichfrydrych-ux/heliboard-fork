// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.settings.SettingsContainer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The ten sections are rows on the home screen, and a row that only exists on the home screen is
 * one the search box cannot offer. Someone who types "clipboard" should be taken to the clipboard
 * screen, not only to the settings on it.
 */
@RunWith(RobolectricTestRunner::class)
class SectionSearchTest {

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `every section is registered`() {
        val container = SettingsContainer(ctx)
        SettingsSections.all.forEach { section ->
            assertNotNull("${section.route} is not registered", container[section.settingKey])
        }
    }

    @Test
    fun `typing a section's own name finds it`() {
        val container = SettingsContainer(ctx)
        SettingsSections.all.forEach { section ->
            val name = ctx.getString(section.titleRes)
            val hits = container.filter(name)
            assertTrue(
                "filter(\"$name\") did not find ${section.route}; found ${hits.map { it.key }}",
                hits.any { it.key == section.settingKey },
            )
        }
    }

    /** A section whose key collides with a setting's would throw when the container is built. */
    @Test
    fun `no section key collides with a setting key`() {
        val keys = SettingsSections.all.map { it.settingKey }
        assertEquals(keys.size, keys.toSet().size)
        SettingsContainer(ctx)
    }
}
