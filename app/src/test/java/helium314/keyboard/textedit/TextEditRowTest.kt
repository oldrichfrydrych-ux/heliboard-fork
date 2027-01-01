// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.isVisible
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.suggestions.SuggestionStripView
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The row of text edits offers what can be done now: selecting first, editing after that. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class, ShadowInputMethodService::class])
class TextEditRowTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val strip: SuggestionStripView

    init {
        ShadowInputMethodService.reset()
        latinIME.setInputView(latinIME.onCreateInputView())
        KeyboardSwitcher.getInstance().reloadMainKeyboard()
        strip = KeyboardSwitcher.getInstance().stripContainer!!.findViewById(R.id.suggestion_strip_view)
    }

    @AfterTest fun reset() {
        ShadowInputMethodService.reset()
        TextEditing.onFieldGone()
    }

    private fun open(text: String, start: Int, end: Int = start) {
        ShadowInputMethodService.text = text
        ShadowInputMethodService.selectionStart = start
        ShadowInputMethodService.selectionEnd = end
        latinIME.inputLogic.mConnection.resetCachesUponCursorMoveAndReturnSuccess(start, end, false)
        TextEditing.open()
        TextEditRow.show(latinIME, strip)
    }

    private fun words() = all(strip.findViewById(R.id.suggestions_strip)).filterIsInstance<TextView>().map { it.text.toString() }.toList()
    private fun string(id: Int) = latinIME.getString(id)
    private fun tap(name: String) = all(strip).filterIsInstance<TextView>().last { it.text == name }.performClick()

    @Test fun `with nothing selected it offers to select and to paste`() {
        open("Ahoj světe. Jak se máš?", 20)
        assertEquals(listOf(string(R.string.tactus_edit_word), string(R.string.tactus_edit_sentence),
            string(R.string.tactus_edit_all), string(android.R.string.paste)), words())
    }

    @Test fun `with a selection it offers the edits and to copy`() {
        open("Ahoj světe.", 0, 4)
        assertEquals("Aa", words().first())
        assertTrue(string(android.R.string.copy) in words())
        assertFalse(string(R.string.tactus_edit_word) in words())
    }

    @Test fun `the word and the sentence get selected`() {
        open("Ahoj světe. Jak se máš? ", 24)
        tap(string(R.string.tactus_edit_word))
        assertEquals("máš", ShadowInputMethodService.selectedText)
        open("Ahoj světe. Jak se máš? ", 24)
        tap(string(R.string.tactus_edit_sentence))
        assertEquals("Jak se máš?", ShadowInputMethodService.selectedText)
        assertTrue(TextEditing.isOpen)
    }

    @Test fun `too much to edit can still be copied`() {
        val long = "a".repeat(TextEditing.MOST_CHARS + 1)
        open(long, 0, long.length)
        assertEquals(listOf(string(R.string.text_edit_too_long), string(android.R.string.copy)), words())
    }

    @Test fun `there is one arrow, and the toolbar's comes back`() {
        val arrow = strip.findViewById<View>(R.id.suggestions_strip_toolbar_key)
        arrow.isVisible = true
        open("Ahoj", 4)
        assertFalse(arrow.isVisible)
        TextEditing.close()
        TextEditRow.show(latinIME, strip)
        assertTrue(arrow.isVisible)
    }

    private fun all(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (child in view.children) yieldAll(all(child))
    }
}
