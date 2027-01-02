// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.keyboard.MainKeyboardView
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.InputAttributes
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.theming.FeedbackTokens
import helium314.keyboard.theming.KbTheme
import helium314.keyboard.theming.MotionTokens
import helium314.keyboard.theming.ShapeTokens
import helium314.keyboard.theming.ThemeStore
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.time.Duration
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The shape of a pressed key as it is really painted, on the real main keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE) // pixels have to be painted here
class KeyShapeDrawingTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val prefs = latinIME.prefs()
    private val switcher = KeyboardSwitcher.getInstance()

    @AfterTest fun tearDown() = prefs.edit { clear() }

    private val squarer = theme(pressed = 2f)

    private fun theme(rest: Float? = 12f, pressed: Float?, profile: String? = null) = KbTheme(
        shape = ShapeTokens(keyRadiusDp = rest),
        motion = MotionTokens(profile = profile),
        feedback = FeedbackTokens(pressedRadiusDp = pressed),
    )

    private fun keyboardWith(theme: KbTheme, borders: Boolean = true): MainKeyboardView {
        prefs.edit {
            clear()
            putString(Settings.PREF_THEME_STYLE, KeyboardTheme.STYLE_MATERIAL)
            putBoolean(Settings.PREF_THEME_KEY_BORDERS, borders)
            putString(Settings.PREF_THEME_COLORS, "shape test")
            putString(Settings.PREF_THEME_COLORS_NIGHT, "shape test")
        }
        ThemeStore.put(latinIME, "shape test", theme)
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT; packageName = "chat"
            imeOptions = EditorInfo.IME_ACTION_NONE // or Enter has a shape of its own, see EnterShape
        }
        Settings.getInstance().loadSettings(latinIME, Locale.ENGLISH, InputAttributes(info, false, latinIME.packageName))
        switcher.onCreateInputView(latinIME, true)
        switcher.loadKeyboard(info, Settings.getValues(), 0, null, null)
        idle(1000)
        val view = switcher.mainKeyboardView!!
        view.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** A letter by its lower case, whichever case the keyboard happens to start in. */
    private fun MainKeyboardView.key(code: Int): Key =
        keyboard!!.getKey(code) ?: keyboard!!.getKey(Character.toUpperCase(code))!!

    private fun MainKeyboardView.paint(): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    private fun MainKeyboardView.touch(key: Key) {
        onKeyPressed(key, false)
        onPrimaryKeyPressed(key, key.drawX, key.y)
    }

    private fun MainKeyboardView.lift(key: Key) {
        onKeyReleased(key, false)
        onPrimaryKeyReleased(key)
    }

    /** Whether the key is painted right inside its corner, where a 12 dp corner is empty and a
     *  2 dp one is not. Follows the key as it shrinks. */
    private fun MainKeyboardView.cornerIsPainted(key: Key, picture: Bitmap = paint()): Boolean {
        val scale = keyMotionOf(key)
        val inset = 1.5f * resources.displayMetrics.density
        val x = key.drawX + paddingLeft + key.drawWidth * (1f - scale) / 2f + inset
        val y = key.y + paddingTop + key.height * (1f - scale) / 2f + inset
        return Color.alpha(picture.getPixel(x.toInt(), y.toInt())) > 127
    }

    private val MainKeyboardView.keyMotion: KeyMotion get() {
        val method = Class.forName("helium314.keyboard.keyboard.KeyboardView").getDeclaredMethod("getKeyMotion")
        method.isAccessible = true
        return method.invoke(this) as KeyMotion
    }

    private fun MainKeyboardView.keyMotionOf(key: Key): Float = keyMotion.scaleOf(key)

    /** Springs jump straight to their end here, so the frames in between are set by hand: the
     *  answer moves the spring started last to a value. */
    private fun MainKeyboardView.stepByHand(): (Float) -> Unit {
        var move: (Float) -> Unit = { }
        ReflectionHelpers.setField(keyMotion, "driver", SpringDriver { _, _, _, _, _, onValue, _ ->
            move = onValue
            Cancellable { }
        })
        return { move(it) }
    }

    private val a = 'a'.code
    private val space = Constants.CODE_SPACE

    @Test fun `a pressed key gets squarer and returns`() {
        val view = keyboardWith(squarer)
        val key = view.key(a)
        val before = view.paint()
        assertFalse(view.cornerIsPainted(key, before), "a resting key is round")

        view.touch(key)
        idle(500)
        assertEquals(MotionSpec.KEY_PRESS_SCALE, view.keyMotionOf(key), 0.01f)
        assertTrue(view.cornerIsPainted(key), "a pressed key is not squarer")

        view.lift(key)
        idle(3000)
        assertTrue(before.sameAs(view.paint()), "the keyboard did not return to what it was")
    }

    /** The background a resting key uses is shared by every key of its kind. */
    @Test fun `the other keys keep their shape`() {
        val view = keyboardWith(squarer)
        view.touch(view.key(a))
        idle(500)
        val picture = view.paint()
        for (other in listOf('s'.code, 'p'.code, space))
            assertFalse(view.cornerIsPainted(view.key(other), picture), "key $other changed its shape")
    }

    @Test fun `every kind of key changes its shape`() {
        val view = keyboardWith(squarer)
        for (code in listOf(a, space, Constants.CODE_ENTER, KeyCode.DELETE)) {
            val key = view.key(code)
            view.touch(key)
            idle(500)
            assertTrue(view.cornerIsPainted(key), "key $code kept its shape")
            view.lift(key)
            idle(3000)
        }
    }

    /** On the way back the key is no longer pressed, so it is painted from the same entry of the
     *  background as the resting keys around it. That is where a radius left behind would show. */
    @Test fun `a key coming back leaves the others alone`() {
        val view = keyboardWith(squarer)
        val before = view.paint()
        val frame = view.stepByHand()
        val key = view.key(a)
        view.touch(key)
        frame(MotionSpec.KEY_PRESS_SCALE)
        view.lift(key)
        for (scale in listOf(0.89f, 0.92f, 0.96f, 0.99f, 1.02f)) {
            frame(scale)
            val picture = view.paint()
            // the corner empties between 0.92 (a radius of 5.3 dp) and 0.96 (8.7 dp)
            assertEquals(scale < 0.94f, view.cornerIsPainted(key, picture), "the key itself at $scale")
            view.invalidateAllKeys()
            val whole = view.paint()
            for (other in listOf('s'.code, 'p'.code))
                assertFalse(view.cornerIsPainted(view.key(other), whole), "key $other changed its shape at $scale")
        }
        frame(1f)
        view.invalidateAllKeys()
        assertTrue(before.sameAs(view.paint()), "the keyboard did not return to what it was")
    }

    @Test fun `a new keyboard in the middle of a press starts at rest`() {
        val view = keyboardWith(squarer)
        val before = view.paint()
        view.key(a).let { view.onPrimaryKeyPressed(it, it.drawX, it.y) }
        idle(500)
        view.setKeyboard(view.keyboard!!)
        assertTrue(before.sameAs(view.paint()))
    }

    @Test fun `nothing changes unless the theme asks for it`() {
        for ((what, theme) in listOf(
            "no pressed radius" to theme(pressed = null),
            "no motion" to theme(pressed = 2f, profile = "none"),
        )) {
            val view = keyboardWith(theme)
            val key = view.key(a)
            view.touch(key)
            idle(500)
            assertFalse(view.cornerIsPainted(key), what)
        }
    }

    /** Without a resting radius of its own the theme leaves the shape to the style's XML. */
    @Test fun `a style or a theme that cannot round its keys paints as it did`() {
        fun pressed(theme: KbTheme, borders: Boolean): Bitmap {
            val view = keyboardWith(theme, borders)
            view.touch(view.key(a))
            idle(500)
            return view.paint()
        }
        assertTrue(pressed(theme(rest = null, pressed = null), true).sameAs(pressed(theme(rest = null, pressed = 24f), true)))
        assertTrue(pressed(theme(pressed = null), false).sameAs(pressed(theme(pressed = 24f), false)))
    }

    private fun lit(strength: Float?) = KbTheme(
        shape = ShapeTokens(keyRadiusDp = 12f),
        feedback = FeedbackTokens(lightStrength = strength),
    )

    /** How far apart the two pictures are at a place inside [key], given as shares of its size. */
    private fun MainKeyboardView.change(key: Key, before: Bitmap, after: Bitmap, atX: Float, atY: Float): Int {
        val x = (key.drawX + paddingLeft + key.drawWidth * atX).toInt()
        val y = (key.y + paddingTop + key.height * atY).toInt()
        val (p, q) = before.getPixel(x, y) to after.getPixel(x, y)
        return listOf<(Int) -> Int>(Color::red, Color::green, Color::blue).sumOf { kotlin.math.abs(it(p) - it(q)) }
    }

    @Test fun `the light is where the finger is and only on its key`() {
        fun pressed(strength: Float?): Bitmap {
            val view = keyboardWith(lit(strength))
            val key = view.key(space)
            view.onPrimaryKeyPressed(key, key.drawX + key.drawWidth / 5, key.y + key.height / 2)
            idle(500)
            return view.paint()
        }
        val dark = pressed(null)
        val light = pressed(0.5f)
        val view = switcher.mainKeyboardView!!
        val key = view.key(space)
        assertTrue(view.change(key, dark, light, 0.2f, 0.5f) > 30, "no light under the finger")
        assertEquals(0, view.change(key, dark, light, 0.85f, 0.5f), "the far end is lit too")
        assertEquals(0, view.change(view.key('b'.code), dark, light, 0.3f, 0.9f), "the key above is lit")
        view.lift(key)
        idle(3000)
        assertEquals(0f, view.keyMotion.runningCount.toFloat())
    }

    @Test fun `the light goes out without a trace`() {
        val view = keyboardWith(lit(0.5f))
        val before = view.paint()
        val key = view.key(a)
        view.touch(key)
        idle(500)
        assertFalse(before.sameAs(view.paint()))
        view.lift(key)
        idle(3000)
        assertTrue(before.sameAs(view.paint()))
    }
}
