// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsActivity
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A theme that is rounded by design, whatever style the settings name. */
@RunWith(RobolectricTestRunner::class)
class RoundedStyleTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    @BeforeTest fun setUp() {
        Robolectric.setupService(LatinIME::class.java)
        ShippedThemes.resetAll(context)
    }
    @AfterTest fun clear() = context.prefs().edit { clear() }

    private fun choose(theme: String, style: String, borders: Boolean) = context.prefs().edit(commit = true) {
        putString(Settings.PREF_THEME_COLORS, theme)
        putString(Settings.PREF_THEME_COLORS_NIGHT, theme)
        putString(Settings.PREF_THEME_STYLE, style)
        putBoolean(Settings.PREF_THEME_KEY_BORDERS, borders)
    }

    @Test fun `a rounded theme has the same keys under every setting`() {
        choose("Pebble", KeyboardTheme.STYLE_ROUNDED, true)
        val wanted = KeyboardTheme.getKeyboardTheme(context)
        KeyboardTheme.STYLES.forEach { style ->
            listOf(false, true).forEach { borders ->
                choose("Pebble", style, borders)
                assertEquals(wanted, KeyboardTheme.getKeyboardTheme(context), "$style $borders")
                val colors = KeyboardTheme.getColorsForCurrentTheme(context)
                assertEquals(KeyboardTheme.STYLE_ROUNDED, colors.themeStyle, "$style $borders")
                assertTrue(colors.hasKeyBorders, "$style $borders")
            }
        }
    }

    @Test fun `the settings are left alone and hold for the other themes`() {
        choose("Pebble", KeyboardTheme.STYLE_MATERIAL, false)
        val rounded = KeyboardTheme.getKeyboardTheme(context)
        choose("Mint", KeyboardTheme.STYLE_MATERIAL, false)
        assertNotEquals(rounded, KeyboardTheme.getKeyboardTheme(context))
        val colors = KeyboardTheme.getColorsForCurrentTheme(context)
        assertEquals(KeyboardTheme.STYLE_MATERIAL, colors.themeStyle)
        assertFalse(colors.hasKeyBorders)
    }

    /** The colour editor shows a theme that is not the chosen one, and the keyboard opens over it. */
    @Test fun `the keys and the colours agree on a theme that is only being edited`() {
        choose("Mint", KeyboardTheme.STYLE_MATERIAL, false)
        val plain = KeyboardTheme.getKeyboardTheme(context)
        SettingsActivity.forceTheme = "Pebble"
        try {
            assertTrue(KeyboardTheme.getColorsForCurrentTheme(context).hasKeyBorders)
            val edited = KeyboardTheme.getKeyboardTheme(context)
            assertNotEquals(plain, edited)
            choose("Pebble", KeyboardTheme.STYLE_MATERIAL, false)
            assertEquals(edited, KeyboardTheme.getKeyboardTheme(context))
            SettingsActivity.forceTheme = "Mint"
            assertEquals(plain, KeyboardTheme.getKeyboardTheme(context))
        } finally {
            SettingsActivity.forceTheme = null
        }
    }

    /** The picker draws themes that are not the chosen one. */
    @Test fun `a thumbnail follows the theme it shows`() {
        choose("Mint", KeyboardTheme.STYLE_MATERIAL, false)
        val colors = KeyboardTheme.getThemeColors("Pebble", KeyboardTheme.STYLE_MATERIAL, context, context.prefs(), false)
        assertTrue(colors.hasKeyBorders)
        assertNotNull(ThemeStore.get(context, "Pebble"))
    }
}
