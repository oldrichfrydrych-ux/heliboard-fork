// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.view.View
import android.view.ViewGroup
import androidx.core.view.isGone
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.expander.panel.SnippetsPanelView
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The snippets panel is a sheet raised over the keyboard, and the way back from it runs through
 * `setMainKeyboardFrame`, which every other layout that covers the keyboard has to call or the
 * panel stays on top of it.
 *
 * Two things have to hold after the way back, and neither follows from the other: the keyboard is
 * showing again, and the panel is stopped. A panel that is only hidden still holds the IME and
 * the resolved text of the user's snippets, and the switcher is a singleton that outlives the
 * service -- so that is a leak, not a tidiness point.
 *
 * Asserted on visibility rather than on `isShowingSnippetsPanel`, which reads `View.isShown`.
 * Nothing here is attached to a window, so `isShown` is false for every view in the tree and no
 * JVM test can assert on it at all. Visibility is what `setMainKeyboardFrame` actually sets.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class])
class SnippetsPanelSwitchTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val switcher = KeyboardSwitcher.getInstance()

    init {
        ShadowLog.setupLogging()
        ShadowLog.stream = System.out
        switcher.onCreateInputView(latinIME, true)
        switcher.reloadMainKeyboard()
    }

    /** The stub inflates without an id of its own, so there is nothing to find by one. */
    private val panel: SnippetsPanelView? get() = switcher.wrapperView?.findPanel()

    private fun View.findPanel(): SnippetsPanelView? {
        if (this is SnippetsPanelView) return this
        if (this !is ViewGroup) return null
        for (i in 0 until childCount) getChildAt(i).findPanel()?.let { return it }
        return null
    }

    @Test fun theKeyboardComesBackWhenTheSnippetsPanelCloses() {
        switcher.setSnippetsKeyboard()
        val raised = assertNotNull(panel, "the panel was never inflated")
        assertFalse(raised.isGone, "the panel did not come up")

        switcher.resetKeyboardStateToAlphabet()

        assertTrue(raised.isGone, "the panel is still over the keyboard")
        assertFalse(
            switcher.mainKeyboardView?.isGone ?: true,
            "the keyboard did not come back"
        )
    }

    @Test fun theSnippetsPanelIsStoppedAndNotMerelyHidden() {
        switcher.setSnippetsKeyboard()
        val list = assertNotNull(
            panel?.findViewById<RecyclerView>(R.id.snippets_list),
            "the panel has no list"
        )
        assertNotNull(list.adapter, "the panel was never started")

        switcher.resetKeyboardStateToAlphabet()

        assertNull(list.adapter, "the panel is hidden but still running, holding the IME")
    }
}
