// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A bundle is keyed by its colour theme's name, so renaming or deleting a colour theme has to
 *  bring the bundle along. These cover the two upstream call sites that do it. */
@RunWith(RobolectricTestRunner::class)
class ThemeLifecycleTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    /** Robolectric does not reset HeliBoard's SharedPreferences between test methods. Clears the
     *  bundles and the colour-theme keys these tests write. */
    @BeforeTest fun clearThemes() {
        val prefs = context.prefs()
        prefs.edit {
            prefs.all.keys
                .filter {
                    it.startsWith("theme_bundle_") ||
                        it.startsWith(Settings.PREF_USER_COLORS_PREFIX) ||
                        it.startsWith(Settings.PREF_USER_ALL_COLORS_PREFIX) ||
                        it.startsWith(Settings.PREF_USER_MORE_COLORS_PREFIX)
                }
                .forEach { remove(it) }
        }
    }

    @Test fun bundleFollowsAColourThemeRename() {
        ThemeStore.put(context, "A", KbTheme(shape = ShapeTokens(keyGapScale = 1.3f)))
        KeyboardTheme.writeUserColors(context.prefs(), "A", emptyList())
        assertTrue(KeyboardTheme.renameUserColors("A", "B", context.prefs()))
        assertNull(ThemeStore.get(context, "A"))
        assertEquals(1.3f, ThemeStore.get(context, "B")?.shape?.keyGapScale)
    }

    @Test fun aRefusedRenameLeavesTheBundleAlone() {
        ThemeStore.put(context, "A", KbTheme(shape = ShapeTokens(keyGapScale = 1.3f)))
        KeyboardTheme.writeUserColors(context.prefs(), "A", emptyList())
        KeyboardTheme.writeUserColors(context.prefs(), "B", emptyList())
        assertFalse(KeyboardTheme.renameUserColors("A", "B", context.prefs()))
        assertEquals(1.3f, ThemeStore.get(context, "A")?.shape?.keyGapScale)
    }

    /** A blank name is the other way upstream refuses a rename. */
    @Test fun aBlankNameLeavesTheBundleAlone() {
        ThemeStore.put(context, "A", KbTheme(shape = ShapeTokens(keyGapScale = 1.3f)))
        KeyboardTheme.writeUserColors(context.prefs(), "A", emptyList())
        assertFalse(KeyboardTheme.renameUserColors("A", "  ", context.prefs()))
        assertEquals(1.3f, ThemeStore.get(context, "A")?.shape?.keyGapScale)
    }

    /** ColorsScreen renames on every keystroke, so the bundle walks through intermediate names.
     *  Wasteful but correct, and it must land on the final name with no orphans behind it. */
    @Test fun walkingThroughIntermediateNamesEndsOnTheFinalOne() {
        ThemeStore.put(context, "A", KbTheme(shape = ShapeTokens(keyGapScale = 1.3f)))
        KeyboardTheme.writeUserColors(context.prefs(), "A", emptyList())
        listOf("A" to "B", "B" to "Bl", "Bl" to "Blue").forEach { (from, to) ->
            KeyboardTheme.renameUserColors(from, to, context.prefs())
        }
        assertEquals(setOf("Blue"), ThemeStore.names(context))
        assertEquals(1.3f, ThemeStore.get(context, "Blue")?.shape?.keyGapScale)
    }

    /** Renaming a colour theme that has no bundle must not invent one. */
    @Test fun renamingAThemeWithNoBundleCreatesNothing() {
        KeyboardTheme.writeUserColors(context.prefs(), "A", emptyList())
        assertTrue(KeyboardTheme.renameUserColors("A", "B", context.prefs()))
        assertEquals(emptySet(), ThemeStore.names(context))
    }

    /** The delete path itself is inline in a Compose dialog, so this covers the store side the
     *  dialog calls; the wiring is checked by hand in Task 10. */
    @Test fun deleteByPrefsRemovesTheBundle() {
        ThemeStore.put(context, "A", KbTheme(shape = ShapeTokens(keyGapScale = 1.3f)))
        ThemeStore.delete(context.prefs(), "A")
        assertNull(ThemeStore.get(context, "A"))
    }
}
