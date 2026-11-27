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
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class KbThemeFileTest {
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

    private val specExample = """
        {"schema":1,"name":"Soft Lavender","mode":"light",
         "surfaces":{"background":"#ECE9F5","key":"#FFFFFF","functionalKey":"#DCD7EC"},
         "text":{"keyLabel":"#1F1B3A","hint":"#5D5875"},
         "accent":"#CFC7FF",
         "shape":{"keyRadius":12,"keyGap":5,"keyHeight":50},
         "motion":{"profile":"soft","duration":1.0}}
    """.trimIndent()

    private fun okName(json: String): String {
        val result = KbThemeFile.decodeAndStore(context, json)
        assertTrue(result is KbThemeFile.ImportResult.Ok, "expected Ok, got $result")
        return result.themeName
    }

    @Test fun theSpecsExampleImports() {
        val name = okName(specExample)
        assertEquals(12f, ThemeStore.get(context, name)?.shape?.keyRadiusDp)
    }

    /**
     * The spec's example writes `keyGap: 5` and `keyHeight: 50`, which read as absolute dp from
     * the prototype's CSS. Our tokens are multipliers on upstream's per-style, per-orientation
     * defaults, and there is no single base to convert against — which is why the mapping was
     * left to this task. So the file carries multipliers, and a value that cannot be one is
     * treated as **unset** rather than clamped: a theme that does not set a token falls through
     * to the built-in default, which is exactly what null means everywhere else in this model.
     * Clamping 5 to 3.0 would instead give a visibly wrong keyboard from a valid-looking file.
     */
    @Test fun outOfRangeGapAndHeightImportAsUnsetRatherThanClamped() {
        val shape = ThemeStore.get(context, okName(specExample))?.shape
        assertNotNull(shape)
        assertNull(shape.keyGapScale)
        assertNull(shape.keyboardHeightScale)
    }

    @Test fun plausibleGapAndHeightMultipliersAreKept() {
        val json = specExample.replace("\"keyGap\":5,\"keyHeight\":50", "\"keyGap\":1.15,\"keyHeight\":0.9")
        val shape = ThemeStore.get(context, okName(json))?.shape
        assertEquals(1.15f, shape?.keyGapScale)
        assertEquals(0.9f, shape?.keyboardHeightScale)
    }

    @Test fun roundTripsThroughEncode() {
        ThemeStore.put(context, "T", KbTheme(shape = ShapeTokens(keyRadiusDp = 9f, keyGapScale = 1.2f)))
        KeyboardTheme.writeUserColors(context.prefs(), "T", emptyList())
        val name = okName(KbThemeFile.encode(context, "T"))
        assertEquals(9f, ThemeStore.get(context, name)?.shape?.keyRadiusDp)
        assertEquals(1.2f, ThemeStore.get(context, name)?.shape?.keyGapScale)
    }

    @Test fun aNewerSchemaIsRefusedNotHalfApplied() {
        val before = ThemeStore.names(context)
        val result = KbThemeFile.decodeAndStore(context, specExample.replace("\"schema\":1", "\"schema\":2"))
        assertTrue(result is KbThemeFile.ImportResult.Failed)
        assertEquals(before, ThemeStore.names(context))
    }

    @Test fun unknownKeysAreIgnored() {
        val json = specExample.replace("\"mode\":\"light\"", "\"mode\":\"light\",\"future\":{\"x\":1}")
        assertTrue(KbThemeFile.decodeAndStore(context, json) is KbThemeFile.ImportResult.Ok)
    }

    @Test fun malformedJsonIsRefused() {
        assertTrue(KbThemeFile.decodeAndStore(context, "{nope") is KbThemeFile.ImportResult.Failed)
    }

    @Test fun importingTwiceDoesNotOverwriteTheFirst() {
        val a = okName(specExample)
        val b = okName(specExample)
        assertNotEquals(a, b)
        assertNotNull(ThemeStore.get(context, a))
    }

    @Test fun theImportedColoursReachUpstreamsStore() {
        val name = okName(specExample)
        val colors = KeyboardTheme.readUserColors(context.prefs(), name)
        val background = colors.firstOrNull { it.name == KeyboardTheme.COLOR_BACKGROUND }
        assertEquals(0xFFECE9F5.toInt(), background?.color)
    }
}
