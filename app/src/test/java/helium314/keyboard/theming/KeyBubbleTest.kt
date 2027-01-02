// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming

import android.view.View.MeasureSpec.UNSPECIFIED
import android.widget.FrameLayout
import android.graphics.Outline
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.KeyPreviewChoreographer
import helium314.keyboard.keyboard.internal.KeyPreviewView
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The bubble over a pressed key, as the real keyboard makes it. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class])
class KeyBubbleTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    @AfterTest fun clear() = latinIME.prefs().edit { clear() }

    private fun bubbleIn(theme: String): KeyPreviewView {
        ShippedThemes.resetAll(latinIME)
        latinIME.prefs().edit(commit = true) {
            putString(Settings.PREF_THEME_COLORS, theme)
            putString(Settings.PREF_THEME_COLORS_NIGHT, theme)
        }
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
        KeyboardSwitcher.getInstance().onCreateInputView(latinIME, true)
        val choreographer = ReflectionHelpers.getField<KeyPreviewChoreographer>(
            KeyboardSwitcher.getInstance().mainKeyboardView, "mKeyPreviewChoreographer")
        val key = Key("g", null, 'g'.code, null, null, 0, Key.BACKGROUND_TYPE_NORMAL, 0, 0, 40, 40, 0, 0)
        return choreographer.getKeyPreviewView(key, FrameLayout(latinIME)).apply {
            text = "g"
            measure(UNSPECIFIED, UNSPECIFIED)
            layout(0, 0, measuredWidth, measuredHeight)
            background.setBounds(0, 0, width, height)
        }
    }

    private fun KeyPreviewView.corner() = Outline().also { background.getOutline(it) }.radius

    @Test fun `in a round theme it is a pill that leaves the key free`() {
        val bubble = bubbleIn("Pebble")
        assertEquals(bubble.width / 2f, bubble.corner())
        val below = bubble.height - bubble.background.bounds.bottom
        assertEquals(bubble.paddingBottom - bubble.paddingTop, below)
        assertTrue(below >= 50, "only $below dp are left for the key")
    }

    /** The panel of a long press goes by the size of this view. */
    @Test fun `it takes the same room as the one it replaces`() {
        val round = bubbleIn("Pebble")
        val column = bubbleIn("Mint")
        assertEquals(
            listOf(column.width, column.height, column.paddingLeft, column.paddingTop, column.paddingRight, column.paddingBottom),
            listOf(round.width, round.height, round.paddingLeft, round.paddingTop, round.paddingRight, round.paddingBottom),
        )
        assertEquals(column.height, column.background.bounds.bottom, "a theme that is not round has changed too")
    }
}
