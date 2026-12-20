// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * What the form knows while it is open: which field is being answered, what has been typed into it,
 * and what the template becomes once it is filled.
 *
 * Pure Kotlin, no Android types, because this is where every rule of the feature lives and a rule
 * that needs a device to test is a rule that does not get tested. The view draws what this says and
 * the controller routes keystrokes into it; neither decides anything.
 */
class SnippetFormTest {

    private fun formOf(template: String) = SnippetForm(template, SnippetFormParser.fields(template))

    @Test fun `typing lands in the active field`() {
        val form = formOf("Zjištění č. {input:Číslo}: ")
        form.type("4")
        form.type("2")
        assertEquals(listOf("42"), form.answers)
    }

    @Test fun `backspace removes the last character and returns true`() {
        val form = formOf("{input:Číslo}")
        form.type("42")
        assertTrue(form.backspace())
        assertEquals(listOf("4"), form.answers)
    }

    @Test fun `backspace on an empty first field returns false`() {
        // Review Focus 1. The controller consumes the keystroke either way -- the user's real text
        // must not lose a character to a form they are still filling in -- but the form reports
        // that it had nothing to delete, so the strip can show that.
        val form = formOf("{input:Číslo}")
        assertFalse(form.backspace())
        assertEquals(listOf(""), form.answers)
    }

    @Test fun `next moves to the following field`() {
        val form = formOf("{input:Jméno} a {input:Příjmení}")
        assertEquals(0, form.activeIndex)
        form.next()
        assertEquals(1, form.activeIndex)
        form.type("Novák")
        assertEquals(listOf("", "Novák"), form.answers)
    }

    @Test fun `choosing sets the answer and completes a choice field`() {
        val form = formOf("Ozvu se {choice:zítra|do konce týdne}.")
        assertFalse(form.isComplete)
        form.choose(1)
        assertEquals(listOf("do konce týdne"), form.answers)
        assertTrue(form.isComplete)
    }

    @Test fun `resolved replaces each span with its answer`() {
        val form = formOf("Zjištění č. {input:Číslo}: {cursor}")
        form.type("7")
        // `{cursor}` is left exactly as it stands: resolvePlaceholders owns it, and this result is
        // handed to it afterwards.
        assertEquals("Zjištění č. 7: {cursor}", form.resolved())
    }

    @Test fun `resolved leaves the rest of the template untouched`() {
        val form = formOf("A {input:X} B {choice:p|q} C")
        form.type("1")
        form.next()
        form.choose(1)
        assertEquals("A 1 B q C", form.resolved())
    }

    @Test fun `a form with one field is complete once answered`() {
        val form = formOf("{input:Číslo}")
        assertFalse(form.isComplete)
        form.type("9")
        assertTrue(form.isComplete)
    }

    @Test fun `a single-option choice is answered on construction`() {
        // The spec: one option is not a question. It resolves straight to that value.
        val form = formOf("Ozvu se {choice:zítra}.")
        assertEquals(listOf("zítra"), form.answers)
        assertEquals("Ozvu se zítra.", form.resolved())
    }

    @Test fun `a form whose every field self-answers is already complete`() {
        // Which is how the controller knows not to open a form for it at all.
        assertTrue(formOf("{choice:a} {choice:b}").isComplete)
    }
}
