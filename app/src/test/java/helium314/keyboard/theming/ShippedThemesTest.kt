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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ShippedThemesTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    /** Robolectric does not reset HeliBoard's SharedPreferences between test methods. */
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

    private fun colorOf(name: String, colorName: String): Int =
        KeyboardTheme.determineUserColor(
            KeyboardTheme.readUserColors(context.prefs(), name), context, colorName, false
        )

    @Test fun thereAreTwelvePresetsInLightDarkPairs() {
        assertEquals(
            listOf(
                "Soft Lavender", "Soft Night", "Paper", "Graphite", "High Contrast Light", "AMOLED Black",
                "Mint", "Mint Dark", "Caret", "Caret Dark", "Depth", "Depth Dark",
            ),
            ShippedThemes.names
        )
    }

    /** Depth is the only preset whose keys are darker than its background, so the two defaults
     *  that assume the opposite are overridden there. Pinned because losing either one puts
     *  white text on a pale strip, or a key-coloured spacebar the eye reads as a gap. */
    @Test fun depthKeepsItsStripAndSpacebarReadable() {
        ShippedThemes.seedIfNeeded(context)
        assertEquals(0xFF0B3B33.toInt(), colorOf("Depth", KeyboardTheme.COLOR_SUGGESTION_TEXT))
        assertEquals(0xFF095E50.toInt(), colorOf("Depth", KeyboardTheme.COLOR_SPACEBAR))
        assertEquals(0xFF07322C.toInt(), colorOf("Depth Dark", KeyboardTheme.COLOR_SPACEBAR))
    }

    @Test fun seedingCreatesBundlesAndColoursForAllSix() {
        ShippedThemes.seedIfNeeded(context)
        ShippedThemes.names.forEach {
            assertNotNull(ThemeStore.get(context, it), "bundle missing for $it")
            assertTrue(context.prefs().contains(Settings.PREF_USER_COLORS_PREFIX + it), "colours missing for $it")
        }
    }

    @Test fun seedingTwiceDoesNotClobberMyEdits() {
        ShippedThemes.seedIfNeeded(context)
        ThemeStore.put(context, "Paper", KbTheme(shape = ShapeTokens(keyGapScale = 9f)))
        ShippedThemes.seedIfNeeded(context)
        assertEquals(9f, ThemeStore.get(context, "Paper")?.shape?.keyGapScale)
    }

    @Test fun resetRestoresAModifiedPreset() {
        ShippedThemes.seedIfNeeded(context)
        val shipped = ThemeStore.get(context, "Paper")
        ThemeStore.put(context, "Paper", KbTheme(shape = ShapeTokens(keyGapScale = 9f)))
        ShippedThemes.resetAll(context)
        assertEquals(shipped, ThemeStore.get(context, "Paper"))
    }

    /** Pinned by the spec's `.kbtheme` example and by the motion prototype, which agree. */
    @Test fun softLavenderMatchesTheSpecsValues() {
        ShippedThemes.seedIfNeeded(context)
        assertEquals(12f, ThemeStore.get(context, "Soft Lavender")!!.shape.keyRadiusDp)
        assertEquals(0xFF1F1B3A.toInt(), colorOf("Soft Lavender", KeyboardTheme.COLOR_TEXT))
        assertEquals(0xFFFFFFFF.toInt(), colorOf("Soft Lavender", KeyboardTheme.COLOR_KEYS))
        assertEquals(0xFFDCD7EC.toInt(), colorOf("Soft Lavender", KeyboardTheme.COLOR_FUNCTIONAL_KEYS))
        assertEquals(0xFF5D5875.toInt(), colorOf("Soft Lavender", KeyboardTheme.COLOR_HINT_TEXT))
        assertEquals(0xFFCFC7FF.toInt(), colorOf("Soft Lavender", KeyboardTheme.COLOR_ACCENT))
        assertEquals(0xFFECE9F5.toInt(), colorOf("Soft Lavender", KeyboardTheme.COLOR_BACKGROUND))
    }

    /** The test that keeps the five hand-picked palettes honest. */
    @Test fun everyPresetsLabelPassesContrastOnItsKey() {
        ShippedThemes.seedIfNeeded(context)
        ShippedThemes.names.forEach { name ->
            val label = colorOf(name, KeyboardTheme.COLOR_TEXT)
            val key = colorOf(name, KeyboardTheme.COLOR_KEYS)
            assertTrue(
                ThemeContrast.passes(label, key),
                "$name label on key is only ${"%.2f".format(ThemeContrast.ratio(label, key))}:1"
            )
        }
    }

    /** Hint text is smaller and easier to get wrong, so it is held to the same bar. */
    @Test fun everyPresetsHintPassesContrastOnItsKey() {
        ShippedThemes.seedIfNeeded(context)
        ShippedThemes.names.forEach { name ->
            val hint = colorOf(name, KeyboardTheme.COLOR_HINT_TEXT)
            val key = colorOf(name, KeyboardTheme.COLOR_KEYS)
            assertTrue(
                ThemeContrast.passes(hint, key),
                "$name hint on key is only ${"%.2f".format(ThemeContrast.ratio(hint, key))}:1"
            )
        }
    }

    /** Seeding must not touch a user's own theme that happens to share no name with a preset. */
    @Test fun seedingLeavesUnrelatedThemesAlone() {
        ThemeStore.put(context, "Mine", KbTheme(shape = ShapeTokens(keyGapScale = 1.7f)))
        KeyboardTheme.writeUserColors(context.prefs(), "Mine", emptyList())
        ShippedThemes.seedIfNeeded(context)
        assertEquals(1.7f, ThemeStore.get(context, "Mine")?.shape?.keyGapScale)
    }

    /** Reset must not resurrect a preset the user deliberately deleted... it restores all six,
     *  which is the documented behaviour, so this pins that it is deliberate. */
    @Test fun resetRecreatesADeletedPreset() {
        ShippedThemes.seedIfNeeded(context)
        ThemeStore.delete(context, "Graphite")
        ShippedThemes.resetAll(context)
        assertNotNull(ThemeStore.get(context, "Graphite"))
    }

    /** The presets were seeded with "soft" before the motion work existed. MotionSpec still
     *  accepts that name, because those themes are on the phone, but what is written from now on
     *  is the canonical one. */
    @Test fun softPresetsNameTheProfileCanonically() {
        ShippedThemes.resetAll(context)
        listOf("Soft Lavender", "Soft Night").forEach { name ->
            assertEquals("expressive", ThemeStore.get(context, name)?.motion?.profile)
        }
    }
}
