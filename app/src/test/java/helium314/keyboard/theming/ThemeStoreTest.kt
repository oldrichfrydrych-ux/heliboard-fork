// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class ThemeStoreTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    /** Robolectric does not reset HeliBoard's SharedPreferences between test methods in a class,
     *  so a bundle written by one test is still there in the next. Clear only this feature's keys
     *  so each test starts from an empty store and [namesListsStoredThemesOnly] can assert an
     *  exact set. */
    @BeforeTest fun clearBundles() {
        val prefs = context.prefs()
        prefs.edit {
            prefs.all.keys.filter { it.startsWith("theme_bundle_") }.forEach { remove(it) }
        }
    }

    @Test fun roundTripsATheme() {
        val theme = KbTheme(shape = ShapeTokens(keyRadiusDp = 12f, keyGapScale = 1.15f))
        ThemeStore.put(context, "Soft Lavender", theme)
        assertEquals(theme, ThemeStore.get(context, "Soft Lavender"))
    }

    @Test fun absentThemeIsNull() {
        assertNull(ThemeStore.get(context, "Nope"))
    }

    @Test fun unknownKeysAreIgnored() {
        context.prefs().edit { putString("theme_bundle_X", """{"shape":{"keyRadiusDp":8.0},"newGroup":{"a":1}}""") }
        assertEquals(8f, ThemeStore.get(context, "X")?.shape?.keyRadiusDp)
    }

    /** The bundles already on a phone still carry `borderWidthDp`, a token this fork removed, and
     *  they are read by this reader rather than by the `.kbtheme` one. A removed *field* has to be
     *  ignored as surely as an unknown group, or a settings backup loses the whole bundle. */
    @Test fun aRemovedTokenInAStoredBundleIsIgnored() {
        context.prefs().edit {
            putString("theme_bundle_X", """{"shape":{"keyRadiusDp":8.0,"borderWidthDp":2.0}}""")
        }
        assertEquals(8f, ThemeStore.get(context, "X")?.shape?.keyRadiusDp)
    }

    // Review Focus 2
    @Test fun corruptJsonResolvesToNull() {
        context.prefs().edit { putString("theme_bundle_X", "{not json") }
        assertNull(ThemeStore.get(context, "X"))
    }

    @Test fun deleteRemovesIt() {
        ThemeStore.put(context, "X", KbTheme())
        ThemeStore.delete(context, "X")
        assertNull(ThemeStore.get(context, "X"))
    }

    @Test fun renameMovesItAndLeavesNoOrphan() {
        ThemeStore.put(context, "A", KbTheme(shape = ShapeTokens(keyGapScale = 2f)))
        ThemeStore.rename(context, "A", "B")
        assertNull(ThemeStore.get(context, "A"))
        assertEquals(2f, ThemeStore.get(context, "B")?.shape?.keyGapScale)
    }

    @Test fun namesListsStoredThemesOnly() {
        ThemeStore.put(context, "A", KbTheme())
        ThemeStore.put(context, "B", KbTheme())
        assertEquals(setOf("A", "B"), ThemeStore.names(context))
    }
}
