// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.text.InputType
import android.view.MotionEvent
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

/** Enter and the stretched keys as they are really painted, on the real main keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE) // pixels have to be painted here
class KeyEffectsDrawingTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val prefs = latinIME.prefs()
    private val switcher = KeyboardSwitcher.getInstance()

    /** A spring still running when a test ends would keep those of the next one from moving. */
    @AfterTest fun tearDown() {
        idle(3000)
        prefs.edit { clear() }
    }

    private fun keyboardFor(action: Int, borders: Boolean = true, profile: String? = null): MainKeyboardView {
        prefs.edit {
            clear()
            putString(Settings.PREF_THEME_STYLE, KeyboardTheme.STYLE_MATERIAL)
            putBoolean(Settings.PREF_THEME_KEY_BORDERS, borders)
            putString(Settings.PREF_THEME_COLORS, "effects test")
            putString(Settings.PREF_THEME_COLORS_NIGHT, "effects test")
        }
        ThemeStore.put(latinIME, "effects test", KbTheme(
            shape = ShapeTokens(keyRadiusDp = 4f), motion = MotionTokens(profile = profile),
        ))
        load(action)
        switcher.onCreateInputView(latinIME, true)
        open(action)
        return switcher.mainKeyboardView!!.also {
            it.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            it.layout(0, 0, it.measuredWidth, it.measuredHeight)
        }
    }

    private fun info(action: Int) = EditorInfo().apply {
        inputType = InputType.TYPE_CLASS_TEXT; packageName = "chat"; imeOptions = action
    }
    private fun load(action: Int) =
        Settings.getInstance().loadSettings(latinIME, Locale.ENGLISH, InputAttributes(info(action), false, latinIME.packageName))
    private fun open(action: Int) {
        load(action)
        switcher.loadKeyboard(info(action), Settings.getValues(), 0, null, null)
        idle(1000)
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun MainKeyboardView.paint(): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { invalidateAllKeys(); draw(Canvas(it)) }
    private val MainKeyboardView.enter: Key get() = keyboard!!.sortedKeys.single { it.hasActionKeyBackground() }

    /** Whether something is painted at a place given in shares of [key]. */
    private fun MainKeyboardView.isPainted(key: Key, atX: Float, atY: Float, picture: Bitmap = paint()): Boolean {
        val x = key.drawX + paddingLeft + (key.drawWidth - 1) * atX
        val y = key.y + paddingTop + (key.height - 1) * atY
        return Color.alpha(picture.getPixel(x.toInt(), y.toInt())) > 127
    }

    /** The side and the corner of Enter: both, side only, or neither. */
    private fun MainKeyboardView.enterShape() = isPainted(enter, 0.01f, 0.5f) to isPainted(enter, 0.05f, 0.08f)

    @Test fun `Enter is painted in the shape of its action`() {
        assertEquals(true to true, keyboardFor(EditorInfo.IME_ACTION_NONE).enterShape(), "new line")
        assertEquals(true to false, keyboardFor(EditorInfo.IME_ACTION_DONE).enterShape(), "done")
        assertEquals(false to false, keyboardFor(EditorInfo.IME_ACTION_SEARCH).enterShape(), "search")
        assertEquals(false to false, keyboardFor(EditorInfo.IME_ACTION_SEND).enterShape(), "send")
    }

    @Test fun `Enter has the theme's colour in every shape`() {
        val colors = listOf(EditorInfo.IME_ACTION_NONE, EditorInfo.IME_ACTION_DONE, EditorInfo.IME_ACTION_SEND).map {
            val view = keyboardFor(it)
            val key = view.enter
            view.paint().getPixel(key.drawX + view.paddingLeft + key.drawWidth / 2, key.y + view.paddingTop + key.height / 8)
        }
        assertEquals(1, colors.toSet().size, "$colors")
    }

    @Test fun `without key borders Enter stays as it was`() {
        val one = keyboardFor(EditorInfo.IME_ACTION_DONE, borders = false)
        assertEquals(null, ReflectionHelpers.getField<Any?>(one.effects, "enter"))
    }

    /** A new field is a new keyboard, and Shift is one too. */
    @Test fun `Shift does not change the shape and another field does`() {
        val view = keyboardFor(EditorInfo.IME_ACTION_NONE)
        val before = view.enterShape()
        view.setKeyboard(view.keyboard!!)
        assertEquals(before, view.enterShape())
        open(EditorInfo.IME_ACTION_DONE)
        assertEquals(true to false, view.enterShape())
        open(EditorInfo.IME_ACTION_NONE)
        assertEquals(before, view.enterShape(), "the shape of the last field stayed")
    }

    private val MainKeyboardView.effects: KeyEffects get() {
        val method = Class.forName("helium314.keyboard.keyboard.KeyboardView").getDeclaredMethod("getKeyEffects")
        method.isAccessible = true
        return method.invoke(this) as KeyEffects
    }
    private val MainKeyboardView.stretch: KeyStretch get() = ReflectionHelpers.getField(effects, "stretch")

    private fun MainKeyboardView.touch(action: Int, x: Int, y: Int, at: Long) {
        val event = MotionEvent.obtain(0, at, action, x.toFloat(), y.toFloat(), 0)
        processMotionEvent(event)
        event.recycle()
    }

    /** Through the real pointer, so that a change in how a swipe is recognised shows here. */
    @Test fun `the spacebar follows the finger and lets go`() {
        val view = keyboardFor(EditorInfo.IME_ACTION_NONE)
        val space = view.keyboard!!.getKey(Constants.CODE_SPACE)!!
        val y = space.y + view.paddingTop + space.height / 2
        val x = space.drawX + view.paddingLeft + space.drawWidth / 4
        view.touch(MotionEvent.ACTION_DOWN, x, y, 0)
        idle(300)
        for (i in 1..10) view.touch(MotionEvent.ACTION_MOVE, x + i * space.drawWidth / 20, y, 300L + i * 10)
        val offset = view.stretch.offsetOf(space)
        assertTrue(offset > 1f && offset <= KeyStretch.LIMIT * space.drawWidth, "$offset")
        view.touch(MotionEvent.ACTION_UP, x + space.drawWidth / 2, y, 500)
        idle(3000)
        assertEquals(0f, view.stretch.offsetOf(space))
    }

    /** Moving the cursor to the start of a sentence turns Shift on, which is another keyboard. The key
     *  is at its full size then, and has no room to stretch into. */
    @Test fun `a key that is no longer shrunk does not reach over its neighbour`() {
        val view = keyboardFor(EditorInfo.IME_ACTION_NONE)
        val space = view.keyboard!!.getKey(Constants.CODE_SPACE)!!
        val y = space.y + view.paddingTop + space.height / 2
        val x = space.drawX + view.paddingLeft + space.drawWidth / 4
        view.touch(MotionEvent.ACTION_DOWN, x, y, 0)
        idle(300)
        for (i in 1..5) view.touch(MotionEvent.ACTION_MOVE, x + i * space.drawWidth / 20, y, 300L + i * 10)
        assertTrue(view.stretch.offsetOf(space) > 1f)
        view.setKeyboard(view.keyboard!!)
        for (i in 6..10) view.touch(MotionEvent.ACTION_MOVE, x + i * space.drawWidth / 20, y, 300L + i * 10)
        assertEquals(0f, view.stretch.offsetOf(space))
        view.touch(MotionEvent.ACTION_UP, x + space.drawWidth / 2, y, 500)
    }

    @Test fun `a letter does not stretch`() {
        val view = keyboardFor(EditorInfo.IME_ACTION_NONE)
        val key = view.keyboard!!.getKey('g'.code) ?: view.keyboard!!.getKey('G'.code)!!
        val (x, y) = key.drawX + view.paddingLeft + 5 to key.y + view.paddingTop + key.height / 2
        view.touch(MotionEvent.ACTION_DOWN, x, y, 0)
        idle(300)
        for (i in 1..5) view.touch(MotionEvent.ACTION_MOVE, x + i, y, 300L + i * 10)
        assertEquals(0f, view.stretch.offsetOf(key))
        view.touch(MotionEvent.ACTION_UP, x + 5, y, 500)
    }
}
