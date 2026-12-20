// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Turning a snippet template into the fields a form has to ask about.
 *
 * Deliberately not a regular expression. `Placeholders.kt` documents why at length: Android's
 * regular expressions are ICU-backed and reject a literal `}`, so a pattern that passes every unit
 * test here throws from a static initialiser on the phone. A hand-written scan has no such
 * asymmetry between the JVM and the device, and the spans this returns are what the insertion
 * later replaces, which a regular expression would have to report separately anyway.
 */
class SnippetFormParserTest {

    @Test fun `no placeholders gives no fields`() {
        assertEquals(emptyList<FormField>(), SnippetFormParser.fields("Děkuji."))
    }

    @Test fun `input field carries its label`() {
        val fields = SnippetFormParser.fields("Zjištění č. {input:Číslo}: ")
        assertEquals(1, fields.size)
        assertEquals(FormField.Kind.INPUT, fields[0].kind)
        assertEquals("Číslo", fields[0].label)
        assertEquals(emptyList<String>(), fields[0].choices)
    }

    @Test fun `choice field carries its options`() {
        val fields = SnippetFormParser.fields("Ozvu se {choice:zítra|do konce týdne}.")
        assertEquals(1, fields.size)
        assertEquals(FormField.Kind.CHOICE, fields[0].kind)
        assertEquals(listOf("zítra", "do konce týdne"), fields[0].choices)
    }

    @Test fun `trailing empty alternative counts`() {
        // An empty alternative means "leave this out" and is a legal choice, so three options here,
        // not two: the spec's `{choice:a||c}` answer, in the shape that is easiest to get wrong.
        assertEquals(listOf("a", "b", ""), SnippetFormParser.fields("{choice:a|b|}")[0].choices)
    }

    @Test fun `single option choice still parses`() {
        // The parser reports it; deciding that one option is not a question belongs to the form.
        val fields = SnippetFormParser.fields("{choice:a}")
        assertEquals(1, fields.size)
        assertEquals(listOf("a"), fields[0].choices)
    }

    @Test fun `empty label parses`() {
        assertEquals("", SnippetFormParser.fields("{input:}")[0].label)
    }

    @Test fun `both kinds in template order`() {
        val fields = SnippetFormParser.fields("A {input:Jméno} B {choice:x|y} C")
        assertEquals(listOf(FormField.Kind.INPUT, FormField.Kind.CHOICE), fields.map { it.kind })
    }

    @Test fun `unclosed placeholder yields nothing`() {
        // Like any unknown placeholder it survives as written rather than vanishing, which it can
        // only do if the form never claims it.
        assertTrue(SnippetFormParser.fields("Zjištění č. {input:Číslo").isEmpty())
    }

    @Test fun `a single option choice is substituted without a form`() {
        // The spec: one option is not a question, it resolves straight to that value. Something has
        // to do the resolving, or the placeholder would reach the text as written.
        assertEquals(
            "Ozvu se zítra.",
            SnippetFormParser.answerSelfEvident("Ozvu se {choice:zítra}."),
        )
    }

    @Test fun `a real question is left for the form`() {
        val template = "Ozvu se {choice:zítra|do konce týdne}, č. {input:Číslo}"
        assertEquals(template, SnippetFormParser.answerSelfEvident(template))
    }

    @Test fun `self-evident answers are substituted alongside real questions`() {
        assertEquals(
            "a {input:X} b",
            SnippetFormParser.answerSelfEvident("{choice:a} {input:X} {choice:b}"),
        )
    }

    @Test fun `template that is only a placeholder`() {
        val template = "{input:Číslo}"
        val field = SnippetFormParser.fields(template).single()
        assertEquals(0, field.start)
        assertEquals(template.length, field.end)
        assertEquals(template, template.substring(field.start, field.end))
    }
}
