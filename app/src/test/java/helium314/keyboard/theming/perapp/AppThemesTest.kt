// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.perapp

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The per-app theme pairs, and the app being typed into.
 *
 * Robolectric rather than a plain JVM test, unlike [helium314.keyboard.suggestionoverride.SuggestionOverrideTest]:
 * the entries live in `SharedPreferences` under one key per app and slot, so the store is part of
 * what is being tested here, not an input to it.
 */
@RunWith(RobolectricTestRunner::class)
class AppThemesTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val own = "cz.olda.keyboard.debug"

    /** Robolectric does not reset HeliBoard's SharedPreferences between test methods, and `current`
     *  is a static. Same reason as [helium314.keyboard.theming.ThemeSlotsTest]'s own setup. */
    @BeforeTest fun clearAppThemeState() {
        AppThemes.rememberApp(null, own)
        val prefs = context.prefs()
        prefs.edit {
            // The theme names too, not only the entries: the rename tests below create a user
            // theme and rename it, and a leftover "Ink 2" from one of them makes renameUserColors
            // refuse the next as a collision.
            prefs.all.keys
                .filter {
                    it.startsWith("theme_app_") || it.startsWith("theme_bundle_") ||
                        it.startsWith("user_colors_") || it.startsWith("user_all_colors_") ||
                        it.startsWith("user_more_colors_")
                }
                .forEach { remove(it) }
        }
    }

    @Test fun noEntryIsNull() {
        assertNull(AppThemes.themeFor(context.prefs(), "cz.x", night = false))
        assertNull(AppThemes.themeFor(context.prefs(), "cz.x", night = true))
    }

    /** Half a pair is a real state, not a broken one: an app that is dark whatever the hour wants
     *  only the day half overridden, its night half already being what the schedule picks. */
    @Test fun theDayAndNightHalvesAreIndependent() {
        AppThemes.setThemeFor(context, "cz.x", night = true, themeName = "Ink")
        assertEquals("Ink", AppThemes.themeFor(context.prefs(), "cz.x", night = true))
        assertNull(AppThemes.themeFor(context.prefs(), "cz.x", night = false))
    }

    @Test fun aBlankStoredValueIsTheSameAsUnset() {
        context.prefs().edit { putString(AppThemes.PREF_DAY_PREFIX + "cz.x", "  ") }
        assertNull(AppThemes.themeFor(context.prefs(), "cz.x", night = false))
    }

    @Test fun aNullOrBlankPackageMatchesNothing() {
        AppThemes.setThemeFor(context, "cz.x", night = false, themeName = "Ink")
        assertNull(AppThemes.themeFor(context.prefs(), null, night = false))
        assertNull(AppThemes.themeFor(context.prefs(), "  ", night = false))
        assertNull(AppThemes.themeFor(context.prefs(), null, night = true))
    }

    /** Review Focus 4, the case `SuggestionOverride.isForced` was written for. */
    @Test fun onePackageDoesNotCarryOneThatExtendsIt() {
        AppThemes.setThemeFor(context, "cz.x", night = false, themeName = "Ink")
        assertNull(AppThemes.themeFor(context.prefs(), "cz.x.pro", night = false))
    }

    /**
     * Review Focus 5. An underscore is legal in a package name, so a scheme with the slot in a
     * suffix would read `theme_app_com.foo.my_night` as both the night key of `com.foo.my` and the
     * day key of `com.foo.my_night`. The slot is in the prefix so that cannot happen.
     */
    @Test fun aPackageWhoseNameLooksLikeTheKeySchemeStillSplits() {
        AppThemes.setThemeFor(context, "com.foo.my", night = false, themeName = "Day one")
        AppThemes.setThemeFor(context, "com.foo.my", night = true, themeName = "Night one")
        AppThemes.setThemeFor(context, "com.foo.my_night", night = false, themeName = "Day two")
        AppThemes.setThemeFor(context, "com.foo.my_night", night = true, themeName = "Night two")

        assertEquals("Day one" to "Night one", AppThemes.pairFor(context.prefs(), "com.foo.my"))
        assertEquals("Day two" to "Night two", AppThemes.pairFor(context.prefs(), "com.foo.my_night"))
        val configured = AppThemes.configuredApps(context.prefs())
        assertEquals(2, configured.size)
        assertEquals("Day one" to "Night one", configured["com.foo.my"])
        assertEquals("Day two" to "Night two", configured["com.foo.my_night"])
    }

    @Test fun configuredAppsListsOnlyWhatWasSet() {
        AppThemes.setThemeFor(context, "cz.x", night = false, themeName = "Ink")
        AppThemes.setThemeFor(context, "cz.x", night = true, themeName = "Ink dark")
        AppThemes.setThemeFor(context, "cz.y", night = true, themeName = "Ink dark")
        assertEquals(
            mapOf("cz.x" to ("Ink" to "Ink dark"), "cz.y" to (null to "Ink dark")),
            AppThemes.configuredApps(context.prefs())
        )
    }

    @Test fun clearingBothHalvesRemovesTheEntry() {
        AppThemes.setThemeFor(context, "cz.x", night = false, themeName = "Ink")
        AppThemes.setThemeFor(context, "cz.x", night = true, themeName = "Ink dark")
        AppThemes.setThemeFor(context, "cz.x", night = false, themeName = null)
        AppThemes.setThemeFor(context, "cz.x", night = true, themeName = null)
        assertTrue(AppThemes.configuredApps(context.prefs()).isEmpty())
        assertTrue(context.prefs().all.keys.none { it.startsWith("theme_app_") })
    }

    @Test fun theCurrentAppIsTheAppBeingTypedIn() {
        AppThemes.rememberApp("cz.x", own)
        assertEquals("cz.x", AppThemes.current)
    }

    /**
     * Review Focus 3. `SuggestionOverride.rememberApp` only returns for the keyboard's own package,
     * which is harmless where a stale value feeds a picker. Here it would mean the keyboard drawn
     * over the app's own settings keeps the theme of whatever app was typed in last.
     */
    @Test fun theKeyboardsOwnPackageClearsTheCurrentApp() {
        AppThemes.rememberApp("cz.x", own)
        AppThemes.rememberApp(own, own)
        assertNull(AppThemes.current)
    }

    @Test fun aBlankPackageClearsTheCurrentApp() {
        AppThemes.rememberApp("cz.x", own)
        AppThemes.rememberApp(null, own)
        assertNull(AppThemes.current)
    }

    // --- renaming a theme carries its entries ----------------------------------------------

    /** Goes through the real rename rather than calling [AppThemes.renameTheme] directly: what is
     *  being pinned is that `KeyboardTheme.renameUserColors`, which already rewrites both global
     *  slots and moves the token bundle, carries the per-app entries too. Without that call the
     *  entries are the only holders left naming a theme that no longer exists, and the settings
     *  dialog -- which drops a half whose theme is gone -- then deletes them. */
    private fun rename(from: String, to: String) =
        KeyboardTheme.renameUserColors(from, to, context.prefs())

    @Test fun renamingAThemeMovesEveryEntryNamingIt() {
        KeyboardTheme.writeUserColors(context.prefs(), "Ink", emptyList())
        AppThemes.setThemeFor(context, "cz.x", night = false, themeName = "Ink")
        AppThemes.setThemeFor(context, "cz.y", night = true, themeName = "Ink")
        AppThemes.setThemeFor(context, "cz.z", night = false, themeName = "Other")

        assertTrue(rename("Ink", "Ink 2"))

        assertEquals("Ink 2", AppThemes.themeFor(context.prefs(), "cz.x", night = false))
        assertEquals("Ink 2", AppThemes.themeFor(context.prefs(), "cz.y", night = true))
        assertEquals("Other", AppThemes.themeFor(context.prefs(), "cz.z", night = false))
    }

    @Test fun renamingMovesOneHalfOfAPairOnly() {
        KeyboardTheme.writeUserColors(context.prefs(), "Ink", emptyList())
        AppThemes.setThemeFor(context, "cz.x", night = false, themeName = "Ink")
        AppThemes.setThemeFor(context, "cz.x", night = true, themeName = "Other")

        assertTrue(rename("Ink", "Ink 2"))

        assertEquals("Ink 2" to "Other", AppThemes.pairFor(context.prefs(), "cz.x"))
    }

    @Test fun renamingSomethingNoEntryNamesChangesNothing() {
        KeyboardTheme.writeUserColors(context.prefs(), "Unused", emptyList())
        AppThemes.setThemeFor(context, "cz.x", night = false, themeName = "Ink")
        val before = context.prefs().all.filterKeys { it.startsWith("theme_app_") }

        assertTrue(rename("Unused", "Unused 2"))

        assertEquals(before, context.prefs().all.filterKeys { it.startsWith("theme_app_") })
    }

    @Test fun activeOverrideFollowsTheCurrentApp() {
        AppThemes.setThemeFor(context, "cz.x", night = false, themeName = "Ink")
        AppThemes.rememberApp("cz.x", own)
        assertEquals("Ink", AppThemes.activeOverride(context, night = false))
        assertNull(AppThemes.activeOverride(context, night = true))
        AppThemes.rememberApp(own, own)
        assertNull(AppThemes.activeOverride(context, night = false))
    }
}
