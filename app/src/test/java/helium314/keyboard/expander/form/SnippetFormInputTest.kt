// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import android.text.InputType
import android.widget.FrameLayout
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.expander.ExpanderShadowKeyboardSwitcher
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.TriggerMode
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Settings
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The assertion the whole design rests on: with a form open, a keystroke does not reach the field.
 *
 * It cannot be made anywhere but here. An IME window is `FLAG_NOT_FOCUSABLE`, so no view inside the
 * keyboard can hold input focus and the characters have to be taken from the event path instead --
 * and whether they really are taken is a fact about `InputLogic`, not about any class in this
 * package.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ExpanderShadowKeyboardSwitcher::class,
    FormShadowHandler::class,
])
class SnippetFormInputTest : SnippetFormHarness() {

    @Test fun `a keystroke with a form open does not reach the field`() {
        SnippetFormController.open("Zjištění č. {input:Číslo}: ", 0, 0, FormTrigger("", "", "", false))
        input('4')
        input('2')
        assertEquals("", text)
        assertEquals(listOf("42"), SnippetFormController.current()!!.answers)
    }

    /** The field stays empty while the answer is typed, so going by the field gives "PETR". */
    @Test fun `only the first letter of an answer is a capital`() {
        ShadowInputMethodService.currentInputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        setText("")
        SnippetFormController.open("{input:Jméno}", 0, 0, FormTrigger("", "", "", false))
        fun caps() = latinIME.inputLogic.getCurrentAutoCapsState(Settings.getValues()) != 0
        assertTrue(caps())
        input('P')
        assertFalse(caps())
        functionalKeyPress(KeyCode.DELETE)
        assertTrue(caps())
        ShadowInputMethodService.currentInputType = InputType.TYPE_CLASS_TEXT
    }

    @Test fun `a keystroke with no form open reaches the field as usual`() {
        input('4')
        assertEquals("4", text)
    }

    @Test fun `a backspace with a form open does not delete the user's text`() {
        setText("hello")
        SnippetFormController.open("{input:Číslo}", 0, 0, FormTrigger("", "", "", false))
        functionalKeyPress(KeyCode.DELETE)
        assertEquals("hello", text)
    }

    @Test fun `finishInput with a form open leaves the field untouched`() {
        setText("hello")
        SnippetFormController.open("{input:Číslo}", 0, 0, FormTrigger("", "", "", false))
        input('4')
        latinIME.mHandler.onFinishInput()
        assertEquals("hello", text)
        assertTrue(!SnippetFormController.isOpen())
    }

    @Test fun `enter with a form open does not reach the field`() {
        // Without this the keyboard's own Enter key would put a newline in the user's text while
        // they are filling in a form. The form has no use for it -- Done is a button -- so it is
        // swallowed rather than acted on.
        setText("hello")
        SnippetFormController.open("{input:Číslo}", 0, 0, FormTrigger("", "", "", false))
        input('\n')
        assertEquals("hello", text)
    }

    /**
     * A regression guard rather than a red-first test: the shadowed `KeyboardSwitcher` never builds
     * a keyboard, so no decoder runs and a swipe inserts nothing here with or without the guard in
     * `onStartBatchInput`. `ExpanderInputLogicTest` records the same limitation for shift. The
     * guard itself is checked on the phone.
     */
    @Test fun `a gesture with a form open inserts nothing`() {
        setText("hello")
        SnippetFormController.open("{input:Číslo}", 0, 0, FormTrigger("", "", "", false))
        latinIME.onStartBatchInput()
        handleMessages()
        assertEquals("hello", text)
    }

    @Test fun `delete word with a form open does not delete the user's text`() {
        // A backspace was already routed into the form; this is its longer-reaching sibling, which
        // went straight past the hook and took a word of the user's real text with it.
        setText("hello world")
        SnippetFormController.open("{input:Číslo}", 0, 0, FormTrigger("", "", "", false))
        functionalKeyPress(KeyCode.DELETE_WORD)
        assertEquals("hello world", text)
    }

    @Test fun `an arrow key with a form open leaves the cursor where it is`() {
        // Done still means "replace what is in front of the cursor". A cursor that moved while the
        // form was open would have it replace something else -- the user's own text.
        setText("hello")
        SnippetFormController.open("{input:Číslo}", 0, 0, FormTrigger("", "", "", false))
        val before = cursor
        functionalKeyPress(KeyCode.ARROW_LEFT)
        assertEquals(before, cursor)
        assertEquals("hello", text)
    }

    @Test fun `committed text with a form open goes into the form, not the field`() {
        // An emoji, or any multi-character key, arrives through onTextInput rather than onCodeInput.
        setText("hello")
        SnippetFormController.open("{input:Číslo}", 0, 0, FormTrigger("", "", "", false))
        latinIME.onTextInput("🙂")
        handleMessages()
        assertEquals("hello", text)
        assertEquals(listOf("🙂"), SnippetFormController.current()!!.answers)
    }

    @Test fun `a cursor move drops the form`() {
        // The field moved under the form: what Done meant to replace is no longer in front of the
        // cursor, so the form goes rather than inserting somewhere it was never asked for.
        setText("hello")
        SnippetFormController.open("{input:Číslo}", 0, 0, FormTrigger("", "", "", false))
        setCursorPosition(2)
        assertFalse(SnippetFormController.isOpen())
    }

    @Test fun `the strip is built only while a form is open`() {
        val parent = FrameLayout(latinIME)
        assertNull(SnippetFormView.create(latinIME, parent))
        SnippetFormController.open("{input:Číslo}", 0, 0, FormTrigger("", "", "", false))
        assertNotNull(SnippetFormView.create(latinIME, parent))
    }

    /**
     * Reported from the device: a snippet that asks something "almost never works -- it gets
     * stuck and nothing happens, I have to tap elsewhere".
     *
     * The form was open all along, and `InputLogic` was handing it every keystroke as designed --
     * but nothing had drawn it, so the keyboard looked dead. `handleSeparatorEvent` paints the
     * strip *before* it runs the expander, and the form the expander then opens arrives too late
     * to be seen. The next thing to paint the strip was the next field's `onStartInputView`:
     * tapping elsewhere, which is exactly what the report describes.
     *
     * Asserted on the strip rather than on `isOpen()`, because a form nobody can see is the bug.
     */
    @Test fun `a form opened by a separator is drawn on the strip at once`() {
        snippet(";zj", "Zjištění č. {input:Číslo}: ", TriggerMode.ON_DELIMITER)
        chainInput(";zj ")
        assertTrue(SnippetFormController.isOpen(), "the separator should have opened a form")
        assertTrue(texts(suggestionStrip).contains("Číslo"), texts(suggestionStrip).toString())
    }

    /**
     * The same for the other path. It was never as badly broken -- the keystroke that opens the
     * form there also asks for a suggestion update, so the form did arrive, half a second later --
     * but "at once" is the contract for both, and half a second of dead keyboard is still dead.
     */
    @Test fun `a form opened by an immediate trigger is drawn on the strip at once`() {
        snippet(";zj", "Zjištění č. {input:Číslo}: ", TriggerMode.IMMEDIATE)
        chainInput(";zj")
        assertTrue(SnippetFormController.isOpen(), "the trigger should have opened a form")
        assertTrue(texts(suggestionStrip).contains("Číslo"), texts(suggestionStrip).toString())
    }

    /** And the third way in: a row tapped in the snippets panel, which asks before inserting. */
    @Test fun `a form opened from the snippets panel is drawn on the strip at once`() {
        val asking = Snippet(";zj", "Zjištění č. {input:Číslo}: ", TriggerMode.IMMEDIATE)
        snippet(asking.trigger, asking.expansion, asking.mode)
        insertSnippet(asking)
        assertTrue(SnippetFormController.isOpen(), "the panel tap should have opened a form")
        assertTrue(texts(suggestionStrip).contains("Číslo"), texts(suggestionStrip).toString())
    }

    @Test fun `an input field with an empty label shows the fallback prompt`() {
        // Review Focus 5: a field whose label was left empty must still say what it wants, rather
        // than showing a blank row with no prompt at all.
        SnippetFormController.open("{input:}", 0, 0, FormTrigger("", "", "", false))
        val strip = SnippetFormView.create(latinIME, FrameLayout(latinIME))!!
        assertTrue(texts(strip).contains(latinIME.getString(R.string.snippet_form_unlabelled)))
    }

    @Test fun `a choice field offers every alternative as a chip`() {
        SnippetFormController.open("{choice:zítra|do konce týdne}", 0, 0, FormTrigger("", "", "", false))
        val strip = SnippetFormView.create(latinIME, FrameLayout(latinIME))!!
        val shown = texts(strip)
        assertTrue(shown.contains("zítra"), shown.toString())
        assertTrue(shown.contains("do konce týdne"), shown.toString())
    }

    private fun texts(view: View): List<String> = when (view) {
        is TextView -> listOf(view.text.toString())
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }
}
