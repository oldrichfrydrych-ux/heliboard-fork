// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import android.widget.FrameLayout
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.expander.ExpanderShadowKeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.R
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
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
        SnippetFormController.open("Zjištění č. {input:Číslo}: ", 0, 0)
        input('4')
        input('2')
        assertEquals("", text)
        assertEquals(listOf("42"), SnippetFormController.current()!!.answers)
    }

    @Test fun `a keystroke with no form open reaches the field as usual`() {
        input('4')
        assertEquals("4", text)
    }

    @Test fun `a backspace with a form open does not delete the user's text`() {
        setText("hello")
        SnippetFormController.open("{input:Číslo}", 0, 0)
        functionalKeyPress(KeyCode.DELETE)
        assertEquals("hello", text)
    }

    @Test fun `finishInput with a form open leaves the field untouched`() {
        setText("hello")
        SnippetFormController.open("{input:Číslo}", 0, 0)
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
        SnippetFormController.open("{input:Číslo}", 0, 0)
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
        SnippetFormController.open("{input:Číslo}", 0, 0)
        latinIME.onStartBatchInput()
        handleMessages()
        assertEquals("hello", text)
    }

    @Test fun `the strip is built only while a form is open`() {
        val parent = FrameLayout(latinIME)
        assertNull(SnippetFormView.create(latinIME, parent))
        SnippetFormController.open("{input:Číslo}", 0, 0)
        assertNotNull(SnippetFormView.create(latinIME, parent))
    }

    @Test fun `an input field with an empty label shows the fallback prompt`() {
        // Review Focus 5: a field whose label was left empty must still say what it wants, rather
        // than showing a blank row with no prompt at all.
        SnippetFormController.open("{input:}", 0, 0)
        val strip = SnippetFormView.create(latinIME, FrameLayout(latinIME))!!
        assertTrue(texts(strip).contains(latinIME.getString(R.string.snippet_form_unlabelled)))
    }

    @Test fun `a choice field offers every alternative as a chip`() {
        SnippetFormController.open("{choice:zítra|do konce týdne}", 0, 0)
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
