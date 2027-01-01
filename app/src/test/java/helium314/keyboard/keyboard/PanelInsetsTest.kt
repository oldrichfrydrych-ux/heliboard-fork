// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard

import android.content.Context
import android.graphics.Insets
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.expander.panel.SnippetsPanelView
import helium314.keyboard.keyboard.clipboard.ClipboardHistoryView
import helium314.keyboard.latin.LatinIME
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * That a panel leaves room for the navigation bar the first time it is opened.
 *
 * The panels are inflated when first needed, and a view that joins a window already on screen hears
 * nothing about the insets until something else asks for them. Until the second opening the bottom
 * row lay under the system's buttons, where a tap on ABC hid the keyboard.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class])
class PanelInsetsTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val switcher = KeyboardSwitcher.getInstance()

    init {
        switcher.onCreateInputView(latinIME, true)
        switcher.reloadMainKeyboard()
        val keyboard = switcher.wrapperView!!
        (keyboard.parent as? ViewGroup)?.removeView(keyboard)
    }

    private val window = Window(latinIME).apply {
        addView(switcher.wrapperView)
        requestApplyInsets()
        nextFrame()
    }

    @Test fun theSnippetsPanelFirstTime() {
        switcher.setSnippetsKeyboard()
        window.nextFrame()
        assertEquals(NAVIGATION_BAR, assertNotNull(find<SnippetsPanelView>()).paddingBottom)
    }

    @Test fun theClipboardFirstTime() {
        switcher.setClipboardKeyboard()
        window.nextFrame()
        assertEquals(NAVIGATION_BAR, assertNotNull(find<ClipboardHistoryView>()).paddingBottom)
    }

    private inline fun <reified T : View> find() = all(switcher.wrapperView!!).filterIsInstance<T>().firstOrNull()

    private fun all(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(all(view.getChildAt(i)))
    }

    /** Hands out the insets the way a real one does: with the next frame, and only if asked to. */
    private class Window(context: Context) : FrameLayout(context) {
        private var asked = false

        @Deprecated("Deprecated in Java")
        override fun requestFitSystemWindows() {
            asked = true
        }

        fun nextFrame() {
            if (!asked) return
            asked = false
            dispatchApplyWindowInsets(WindowInsets.Builder()
                .setInsets(WindowInsets.Type.systemBars(), Insets.of(0, 0, 0, NAVIGATION_BAR))
                .build())
        }
    }

    private companion object {
        const val NAVIGATION_BAR = 48
    }
}
