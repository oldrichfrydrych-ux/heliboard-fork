// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The one object the keyboard talks to about an open form: is one open, here is a key event, here
 * is the finished text.
 *
 * A single object rather than a field on `LatinIME` for the same reason the rest of `expander/`
 * is: the hook in `InputLogic` has to be one line that asks a question, so that a merge with
 * upstream sees a call and not a design.
 */
class SnippetFormControllerTest {

    @AfterTest fun closeAnyOpenForm() = SnippetFormController.cancel()

    @Test fun `open returns false for a template with no fields`() {
        assertFalse(SnippetFormController.open("Děkuji.", 7, 0, FormTrigger(";dk", ";dk", ";dk", false)))
        assertFalse(SnippetFormController.isOpen())
    }

    @Test fun `open returns false when every field self-answers`() {
        // "{choice:a}" is not a question, so there is nothing to show: the caller expands as usual.
        assertFalse(SnippetFormController.open("Ozvu se {choice:zítra}.", 3, 0, FormTrigger(";dk", ";dk", ";dk", false)))
        assertFalse(SnippetFormController.isOpen())
    }

    @Test fun `open returns true and reports a form open`() {
        assertTrue(SnippetFormController.open("Zjištění č. {input:Číslo}: ", 3, 0, FormTrigger(";zj", ";zj", ";zj", false)))
        assertTrue(SnippetFormController.isOpen())
    }

    @Test fun `a letter is consumed while a form is open`() {
        SnippetFormController.open("{input:Číslo}", 0, 0, FormTrigger("", "", "", false))
        assertTrue(SnippetFormController.onCodePoint('4'.code))
    }

    @Test fun `nothing is consumed when no form is open`() {
        assertFalse(SnippetFormController.onCodePoint('4'.code))
    }

    @Test fun `cancel closes the form and finish then returns null`() {
        SnippetFormController.open("{input:Číslo}", 0, 0, FormTrigger("", "", "", false))
        SnippetFormController.cancel()
        assertFalse(SnippetFormController.isOpen())
        assertNull(SnippetFormController.finish())
    }

    @Test fun `finish returns the substituted template and the replace counts it was opened with`() {
        SnippetFormController.open("Zjištění č. {input:Číslo}: {cursor}", 3, 2, FormTrigger(";zj", ";zj", ";zj", false))
        SnippetFormController.onCodePoint('7'.code)
        val result = SnippetFormController.finish()!!
        assertEquals("Zjištění č. 7: {cursor}", result.template)
        assertEquals(3, result.composingToReplace)
        assertEquals(2, result.committedToReplace)
        // What must still be in front of the cursor when the text is inserted, and what the case
        // rule reads: carried from `open` so that nothing has to be guessed at Done.
        assertEquals(";zj", result.typedTrigger)
        assertEquals(";zj", result.storedTrigger)
        // Finishing closes it: a second Done must not insert the text twice.
        assertFalse(SnippetFormController.isOpen())
    }

    @Test fun `dropOnFinishInput closes the form and inserts nothing`() {
        // Review Focus 4. The keyboard closing is the same answer as Cancel, and the only safe one:
        // a form restored into a different field would insert text where it was never asked for.
        SnippetFormController.open("{input:Číslo}", 0, 0, FormTrigger("", "", "", false))
        SnippetFormController.onCodePoint('4'.code)
        SnippetFormController.dropOnFinishInput()
        assertFalse(SnippetFormController.isOpen())
        assertNull(SnippetFormController.finish())
    }
}
