// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * That [ThemeStore] stops re-parsing the same JSON, without going stale.
 *
 * One settings load asks for the active theme eight times -- `Settings.java` six and
 * `SettingsValues.java` two, through `ThemeResolver.active` -- and each one parsed the bundle
 * again.
 *
 * The cache is keyed on the stored string, the pattern `SnippetStore` uses, so there is no
 * invalidation to get wrong: `SharedPreferences` serves the string from memory, which covers every
 * writer including the settings screen and a backup restore. It is keyed per theme name rather
 * than holding one snapshot, because `ThemeThumbnail` asks for a different name for every entry in
 * the theme picker and a single slot would thrash across the list.
 */
@RunWith(RobolectricTestRunner::class)
class ThemeStoreCacheTest {

    private lateinit var prefs: SharedPreferences

    private val slow = KbTheme(motion = MotionTokens(durationMultiplier = 2f))
    private val quick = KbTheme(motion = MotionTokens(durationMultiplier = 0.5f))

    @BeforeTest fun freshPreferences() {
        prefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("theme-store-cache-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    @Test fun aStoredThemeChangeIsVisibleImmediately() {
        ThemeStore.put(prefs, "mine", slow)
        assertEquals(slow, ThemeStore.get(prefs, "mine"))

        ThemeStore.put(prefs, "mine", quick)
        assertEquals(quick, ThemeStore.get(prefs, "mine"), "the cache went stale on a write")
    }

    @Test fun deletingAThemeIsVisibleImmediately() {
        ThemeStore.put(prefs, "mine", slow)
        ThemeStore.get(prefs, "mine")

        ThemeStore.delete(prefs, "mine")
        assertNull(ThemeStore.get(prefs, "mine"), "the cache served a deleted theme")
    }

    @Test fun renamingTakesTheBundleWithIt() {
        ThemeStore.put(prefs, "before", slow)
        ThemeStore.get(prefs, "before")

        ThemeStore.rename(prefs, "before", "after")

        assertNull(ThemeStore.get(prefs, "before"), "the cache served the old name")
        assertEquals(slow, ThemeStore.get(prefs, "after"))
    }

    @Test fun repeatedReadsOfAnUnchangedThemeDoNotReparse() {
        ThemeStore.put(prefs, "mine", slow)
        assertSame(
            ThemeStore.get(prefs, "mine"),
            ThemeStore.get(prefs, "mine"),
            "the bundle was parsed again for an unchanged string",
        )
    }

    /** The theme picker's case: a thumbnail per theme, each a different name. */
    @Test fun twoThemesStayCachedAtTheSameTime() {
        ThemeStore.put(prefs, "one", slow)
        ThemeStore.put(prefs, "two", quick)

        val firstOne = ThemeStore.get(prefs, "one")
        ThemeStore.get(prefs, "two")

        assertSame(firstOne, ThemeStore.get(prefs, "one"), "reading another theme evicted this one")
    }
}
