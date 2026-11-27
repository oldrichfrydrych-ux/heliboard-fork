// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ThemeBackgroundTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    /** Robolectric does not reset HeliBoard's SharedPreferences between test methods, and
     *  `sCachedBackgroundImages` is a static array that outlives them too. */
    @BeforeTest fun clearBackgroundState() {
        Settings.clearCachedBackgroundImages()
        val prefs = context.prefs()
        prefs.edit {
            prefs.all.keys
                .filter {
                    it.startsWith("theme_bundle_") ||
                        it == Settings.PREF_THEME_COLORS ||
                        it == Settings.PREF_THEME_COLORS_NIGHT
                }
                .forEach { remove(it) }
        }
    }

    @Test fun noThemeAndNoImageGivesNull() {
        assertNull(Settings.readUserBackgroundImage(context, false))
    }

    @Test fun themeGradientIsUsedWhenNoImageFile() {
        ThemeStore.put(context, "T", KbTheme(background = BackgroundTokens(gradientFrom = Color.RED, gradientTo = Color.BLUE)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertTrue(Settings.readUserBackgroundImage(context, false) is GradientDrawable)
    }

    @Test fun solidOnlyGivesAColorDrawable() {
        ThemeStore.put(context, "T", KbTheme(background = BackgroundTokens(solid = Color.GREEN)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertEquals(Color.GREEN, (Settings.readUserBackgroundImage(context, false) as ColorDrawable).color)
    }

    @Test fun silentThemeStillGivesNull() {
        ThemeStore.put(context, "T", KbTheme())
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertNull(Settings.readUserBackgroundImage(context, false))
    }

    /** The background must come from the slot the *caller named*, not from re-deriving the slot.
     *  `getThemeColors` passes an `isNight` that can come from `SettingsActivity.forceNight`, the
     *  settings preview flag, which [ThemeSlots] knows nothing about — so re-deriving would show
     *  the preview's colours against the other slot's background. */
    @Test fun theNightFlagSelectsThatSlotsBackground() {
        ThemeStore.put(context, "Day", KbTheme(background = BackgroundTokens(solid = Color.GREEN)))
        ThemeStore.put(context, "Night", KbTheme(background = BackgroundTokens(solid = Color.RED)))
        context.prefs().edit {
            putString(Settings.PREF_THEME_COLORS, "Day")
            putString(Settings.PREF_THEME_COLORS_NIGHT, "Night")
        }
        assertEquals(Color.GREEN, (Settings.readUserBackgroundImage(context, false) as ColorDrawable).color)
        assertEquals(Color.RED, (Settings.readUserBackgroundImage(context, true) as ColorDrawable).color)
    }

    /** A themed background must not land in `sCachedBackgroundImages`: that cache is keyed by
     *  night and orientation only, so a cached gradient would outlive the theme that set it. */
    @Test fun switchingThemeChangesTheBackgroundWithNoStaleCache() {
        ThemeStore.put(context, "A", KbTheme(background = BackgroundTokens(solid = Color.GREEN)))
        ThemeStore.put(context, "B", KbTheme(background = BackgroundTokens(solid = Color.RED)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "A") }
        assertEquals(Color.GREEN, (Settings.readUserBackgroundImage(context, false) as ColorDrawable).color)
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "B") }
        assertEquals(Color.RED, (Settings.readUserBackgroundImage(context, false) as ColorDrawable).color)
    }

    /** A gradient needs both ends; one alone is not enough to draw. */
    @Test fun aHalfSetGradientIsIgnored() {
        ThemeStore.put(context, "T", KbTheme(background = BackgroundTokens(gradientFrom = Color.RED)))
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertNull(Settings.readUserBackgroundImage(context, false))
    }

    /** Both set: the gradient wins over the solid, since it is the more specific choice. */
    @Test fun aGradientWinsOverASolid() {
        ThemeStore.put(
            context,
            "T",
            KbTheme(background = BackgroundTokens(solid = Color.GREEN, gradientFrom = Color.RED, gradientTo = Color.BLUE))
        )
        context.prefs().edit { putString(Settings.PREF_THEME_COLORS, "T") }
        assertTrue(Settings.readUserBackgroundImage(context, false) is GradientDrawable)
    }
}
