// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.expander.ExpanderShadowKeyboardSwitcher
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetUsage
import helium314.keyboard.expander.TriggerMode
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The feature end to end: a snippet with a form placeholder asks before it inserts.
 *
 * The expansion is applied on Done as one edit, by the same path every other snippet goes through,
 * which is what keeps a single backspace reverting it. Until then the abbreviation is still in the
 * field, untouched -- so cancelling, or the keyboard closing, leaves exactly what the user typed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ExpanderShadowKeyboardSwitcher::class,
    FormShadowHandler::class,
])
class SnippetFormExpansionTest : SnippetFormHarness() {

    @Test fun `a snippet with no form placeholder expands as it does today`() {
        snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        chainInput(";dk")
        assertEquals("Děkuji", text)
        assertFalse(SnippetFormController.isOpen())
    }

    @Test fun `a snippet with an input placeholder opens a form instead of inserting`() {
        snippet(";zj", "Zjištění č. {input:Číslo}: {cursor}", TriggerMode.IMMEDIATE)
        chainInput(";zj")
        assertEquals(";zj", text)
        assertTrue(SnippetFormController.isOpen())
    }

    @Test fun `confirming inserts the resolved text once`() {
        snippet(";zj", "Zjištění č. {input:Číslo}: {cursor}", TriggerMode.IMMEDIATE)
        chainInput(";zj")
        input('7')
        confirm()
        assertEquals("Zjištění č. 7: ", text)
        assertEquals(text.length, cursor)
    }

    @Test fun `cancelling inserts nothing and leaves the abbreviation`() {
        snippet(";zj", "Zjištění č. {input:Číslo}: {cursor}", TriggerMode.IMMEDIATE)
        chainInput(";zj")
        input('7')
        SnippetFormController.cancel()
        assertEquals(";zj", text)
    }

    @Test fun `one backspace after confirming reverts the expansion`() {
        snippet(";zj", "Zjištění č. {input:Číslo}: {cursor}", TriggerMode.IMMEDIATE)
        chainInput(";zj")
        input('7')
        confirm()
        functionalKeyPress(KeyCode.DELETE)
        assertEquals(";zj", text)
    }

    @Test fun `a choice is answered from the strip and inserted`() {
        snippet(";dk", "Ozvu se {choice:zítra|do konce týdne}.", TriggerMode.IMMEDIATE)
        chainInput(";dk")
        assertTrue(SnippetFormController.isOpen())
        SnippetFormController.choose(1)
        confirm()
        assertEquals("Ozvu se do konce týdne.", text)
    }

    @Test fun `a delimiter snippet with an input placeholder opens a form on its separator`() {
        snippet(";zj", "Zjištění č. {input:Číslo}", TriggerMode.ON_DELIMITER)
        chainInput(";zj")
        assertFalse(SnippetFormController.isOpen())
        input(' ')
        // The abbreviation and its separator are both still there, waiting to be replaced.
        assertEquals(";zj ", text)
        assertTrue(SnippetFormController.isOpen())
    }

    @Test fun `confirming a delimiter form keeps the separator`() {
        snippet(";zj", "Zjištění č. {input:Číslo}", TriggerMode.ON_DELIMITER)
        chainInput(";zj ")
        input('7')
        confirm()
        assertEquals("Zjištění č. 7 ", text)
    }

    @Test fun `confirming after the field changed under the form inserts nothing`() {
        // The abbreviation the expansion was going to replace is no longer in front of the cursor,
        // so Done would delete somebody else's characters. It inserts nothing instead.
        snippet(";zj", "Zjištění č. {input:Číslo}", TriggerMode.IMMEDIATE)
        chainInput(";zj")
        input('7')
        setText("hello")
        val result = SnippetFormController.finish()
        if (result != null) latinIME.insertSnippetForm(result)
        handleMessages()
        assertEquals("hello", text)
    }

    @Test fun `a trigger typed in capitals expands in capitals through a form`() {
        // The case rule is the fork's own and applies to every other expansion; a form must not be
        // the one path that quietly drops it.
        snippet(";zj", "zjištění č. {input:Číslo}", TriggerMode.IMMEDIATE)
        chainInput(";ZJ")
        input('7')
        confirm()
        assertEquals("ZJIŠTĚNÍ Č. 7", text)
    }

    @Test fun `a delimiter form counts its use under the snippet's own trigger`() {
        // The separator is part of what this path replaces, so the text in front of the cursor is
        // ";zj " -- counting the use under that string would leave the snippet itself at zero and
        // drop it out of the panel's most-used order.
        snippet(";zj", "Zjištění č. {input:Číslo}", TriggerMode.ON_DELIMITER)
        chainInput(";zj ")
        input('7')
        confirm()
        // Read rather than pendingFor: a flush can move the count to the file mid-test, and read
        // merges both halves.
        val counted = SnippetUsage.read(latinIME)
        assertEquals(1, counted[";zj"]?.count)
        assertNull(counted[";zj "])
    }

    @Test fun `a nested snippet's own placeholder survives as written`() {
        // The spec says a nested snippet's fields join the outer form's list. They do not, as built:
        // the form is parsed from the template as stored and {snippet:} is resolved afterwards, so a
        // nested {input:} reaches the text as written -- the same as any placeholder nothing claims.
        // No crash and nothing silently dropped, but no form either. Pinned here as a known limit.
        snippet(";in", "{input:X}", TriggerMode.ON_DELIMITER)
        snippet(";out", "A {snippet:;in} B", TriggerMode.IMMEDIATE)
        chainInput(";out")
        assertEquals("A {input:X} B", text)
        assertFalse(SnippetFormController.isOpen())
    }

    // ------- the snippets panel -------

    @Test fun `a panel tap on a snippet with a form placeholder opens a form`() {
        // Before this, a tap inserted "Zjištění č. {input:Číslo}" with the placeholder as written --
        // the one path where a raw placeholder still reached the text once typing a trigger asked.
        val s = Snippet(";zj", "Zjištění č. {input:Číslo}", TriggerMode.ON_DELIMITER)
        snippet(s.trigger, s.expansion, s.mode)
        setText("")
        insertSnippet(s)
        assertEquals("", text)
        assertTrue(SnippetFormController.isOpen())
    }

    @Test fun `confirming a form opened from the panel replaces what was typed of the query`() {
        val s = Snippet(";zj", "Zjištění č. {input:Číslo}", TriggerMode.ON_DELIMITER)
        snippet(s.trigger, s.expansion, s.mode)
        chainInput("Zji")
        insertSnippet(s)
        input('7')
        confirm()
        // The query the panel was filtered by is what the insertion takes back out, form or no form.
        assertEquals("Zjištění č. 7", text)
    }

    @Test fun `a form opened from the panel over a selection still wraps the selection`() {
        // `{selection}` is resolved when the text is inserted, which with a form is at Done rather
        // than at the tap -- the selection has to survive until then, and it does, because every
        // keystroke goes to the form and a cursor move closes it.
        val s = Snippet(";q", "„{selection}“ {input:Poznámka}", TriggerMode.ON_DELIMITER)
        snippet(s.trigger, s.expansion, s.mode)
        setText("ahoj")
        setCursorPosition(0, 4)
        insertSnippet(s)
        assertTrue(SnippetFormController.isOpen())
        input('!')
        confirm()
        assertEquals("„ahoj“ !", text)
    }

    @Test fun `a panel tap on a snippet with no form placeholder still inserts at once`() {
        val s = Snippet(";dk", "Děkuji", TriggerMode.ON_DELIMITER)
        snippet(s.trigger, s.expansion, s.mode)
        setText("")
        insertSnippet(s)
        assertEquals("Děkuji", text)
        assertFalse(SnippetFormController.isOpen())
    }

    /** What the strip's Done button does. */
    private fun confirm() {
        val result = SnippetFormController.finish()!!
        latinIME.insertSnippetForm(result)
        handleMessages()
    }
}

/**
 * The same feature where no suggestion strip can exist -- the toolbar set to hidden, or emoji search
 * holding the strip. No form opens, because nothing could draw it and an open form swallows every
 * keystroke: a keyboard that looks frozen, with no Done to tap. The snippet expands as it did before
 * the feature existed instead, placeholder and all, which is at least visible.
 *
 * It is the same harness with `hasSuggestionStrip` turned off, so `hasSuggestionStripView()` answers
 * false, as it does on a phone whose toolbar is hidden.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ExpanderShadowKeyboardSwitcher::class,
    FormShadowHandler::class,
])
class SnippetFormWithoutStripTest : SnippetFormHarness() {

    override val hasSuggestionStrip = false

    @Test fun `no form opens when there is nowhere to draw it`() {
        snippet(";zj", "Zjištění č. {input:Číslo}", TriggerMode.IMMEDIATE)
        chainInput(";zj")
        assertFalse(SnippetFormController.isOpen())
        assertEquals("Zjištění č. {input:Číslo}", text)
    }

    @Test fun `a snippet with no form placeholder still expands`() {
        snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
        chainInput(";dk")
        assertEquals("Děkuji", text)
    }
}
