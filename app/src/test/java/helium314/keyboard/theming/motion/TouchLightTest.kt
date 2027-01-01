// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.content.Context
import android.graphics.Color
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.brightenOrDarken
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.theming.ShippedThemes
import helium314.keyboard.theming.ThemeContrast
import helium314.keyboard.theming.ThemeStore
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** When a key is lit, how brightly, and that its letter can still be read. */
@RunWith(RobolectricTestRunner::class)
class TouchLightTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    private class Started(val from: Float, val to: Float, val spec: SpringSpec, val onValue: (Float) -> Unit, val onEnd: () -> Unit) {
        var cancelled = false
    }
    private val started = mutableListOf<Started>()
    private val driver = SpringDriver { from, to, spec, _, _, onValue, onEnd ->
        val s = Started(from, to, spec, onValue, onEnd).also { started += it }
        Cancellable { s.cancelled = true }
    }

    @BeforeTest fun setUp() {
        Robolectric.setupService(LatinIME::class.java)
        ShippedThemes.resetAll(context)
    }
    @AfterTest fun clear() = context.prefs().edit { clear() }

    private fun colors(theme: String): Colors {
        context.prefs().edit(commit = true) {
            putString(Settings.PREF_THEME_COLORS, theme)
            putString(Settings.PREF_THEME_COLORS_NIGHT, theme)
        }
        return KeyboardTheme.getColorsForCurrentTheme(context)
    }

    private fun light() = TouchLight(colors("Pebble"), 0.2f, driver) {}
    private fun key(label: String) =
        Key(label, null, label[0].code, null, null, 0, Key.BACKGROUND_TYPE_NORMAL, 0, 0, 40, 40, 0, 0)

    @Test fun `it comes on with the press and goes out after the release`() {
        val light = light()
        val a = key("a")
        light.press(a, 10f, 10f)
        assertEquals(1f, started.last().to)
        assertEquals(SpringSpec(1f, 3800f), started.last().spec)
        started.last().onValue(0.7f)
        assertEquals(0.7f, light.levelOf(a))
        light.release(a)
        assertEquals(0.7f, started.last().from, "it jumped on release")
        assertEquals(0f, started.last().to)
        assertEquals(SpringSpec(1f, 1600f), started.last().spec)
        started.last().onEnd()
        assertEquals(0f, light.levelOf(a))
    }

    @Test fun `a finger resting on a key keeps it lit`() {
        val light = light()
        val a = key("a")
        light.press(a, 10f, 10f)
        started.last().onEnd()
        assertEquals(1f, light.levelOf(a))
    }

    @Test fun `the same key twice in a row goes on from where it was`() {
        val light = light()
        val a = key("a")
        light.press(a, 10f, 10f)
        started.last().onEnd()
        light.release(a)
        started.last().onValue(0.4f)
        light.press(a, 30f, 30f)
        assertEquals(0.4f, started.last().from)
        assertTrue(started[started.size - 2].cancelled)
    }

    @Test fun `no more than four keys are held lit`() {
        val light = light()
        val keys = "abcde".map { key(it.toString()) }
        keys.forEach { light.press(it, 1f, 1f); started.last().onEnd() }
        assertEquals(listOf(0f, 1f, 1f, 1f, 1f), keys.map { light.levelOf(it) })
    }

    @Test fun `without motion nothing is started`() {
        val light = light()
        light.motion = Motion(MotionProfile.NONE, 1f, false)
        light.press(key("a"), 1f, 1f)
        assertTrue(started.isEmpty())
    }

    @Test fun `a theme that asks for no light gets no object`() {
        assertNull(TouchLight.of(context, colors("Ledger")) {})
        assertNull(TouchLight.of(context, colors("Mint")) {})
        assertNotNull(TouchLight.of(context, colors("Pebble")) {})
    }

    @Test fun `a light that would drown the letter is lowered`() {
        assertEquals(0.3f, TouchLight.readable(0.3f, Color.BLACK, Color.WHITE, Color.BLACK, 4.5))
        val lowered = TouchLight.readable(1f, Color.BLACK, Color.WHITE, Color.BLACK, 4.5)
        assertTrue(lowered in 0.3f..0.7f, "$lowered")
        val lit = ColorUtils.blendARGB(Color.WHITE, Color.BLACK, lowered)
        assertTrue(ThemeContrast.passes(Color.BLACK, lit))
        assertEquals(0f, TouchLight.readable(1f, Color.WHITE, Color.WHITE, Color.LTGRAY, 4.5), "unreadable to begin with")
    }

    /** What the shipped themes ask for is what they get on a letter, pressed or not. */
    @Test fun `the light of every shipped theme leaves its letters readable`() {
        val drowned = ShippedThemes.names.mapNotNull { name ->
            val wanted = ThemeStore.get(context, name)?.feedback?.lightStrength ?: return@mapNotNull null
            val colors = colors(name)
            val resting = colors.get(ColorType.KEY_BACKGROUND)
            val worst = listOf(resting, brightenOrDarken(resting, true)).minOf { background ->
                minOf(
                    TouchLight.readable(1f, colors.get(ColorType.GESTURE_TRAIL), background, colors.get(ColorType.KEY_TEXT), 4.5),
                    TouchLight.readable(1f, colors.get(ColorType.GESTURE_TRAIL), background, colors.get(ColorType.KEY_HINT_TEXT), 3.0),
                )
            }
            if (worst < wanted) "$name asks for $wanted and can have $worst" else null
        }
        assertEquals(emptyList(), drowned)
    }
}
