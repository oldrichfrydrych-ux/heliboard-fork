// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import helium314.keyboard.expander.form.SnippetFormParser.Problem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The T7 notation, one test per line of the design's table and per way of writing it wrong. */
class SnippetFormNotationTest {
    private fun only(template: String) = SnippetFormParser.fields(template).single()
    private fun none(template: String) {
        assertTrue(SnippetFormParser.fields(template).isEmpty(), template)
        assertEquals(template, SnippetFormParser.answerSelfEvident(template))
    }

    // ------- what was there before keeps its meaning -------

    @Test fun `today's input keeps everything as its label`() {
        for (label in listOf("Město=Praha", "a|b", "last", "last:x", "čas 8:00", "=x:y")) {
            val field = only("{input:$label}")
            assertEquals(label, field.label)
            assertNull(field.default)
            assertEquals(false, field.last)
        }
    }

    @Test fun `today's choice keeps colons and equals signs in its options`() {
        val field = only("{choice:a:b|c=d}")
        assertEquals(listOf("a:b", "c=d"), field.choices)
        assertNull(field.group)
    }

    // ------- default and last value -------

    @Test fun `a default stands before the colon`() {
        val field = only("{input=Praha:Město}")
        assertEquals("Město", field.label)
        assertEquals("Praha", field.default)
        assertEquals(false, field.last)
    }

    @Test fun `the label is what follows the last colon`() {
        val field = only("{input=8:00:Čas}")
        assertEquals("Čas", field.label)
        assertEquals("8:00", field.default)
    }

    @Test fun `a default without a label is allowed`() {
        val field = only("{input=Praha:}")
        assertEquals("", field.label)
        assertEquals("Praha", field.default)
    }

    @Test fun `last asks for the value used last time`() {
        val field = only("{input last:Město}")
        assertEquals("Město", field.label)
        assertEquals(true, field.last)
        assertNull(field.default)
    }

    @Test fun `last keeps colons in its label, as input does`() =
        assertEquals("a:b", only("{input last:a:b}").label)

    @Test fun `last can have a default`() {
        val field = only("{input last=Praha:Město}")
        assertEquals("Město", field.label)
        assertEquals("Praha", field.default)
        assertEquals(true, field.last)
    }

    @Test fun `a mistyped input stays as written`() {
        for (template in listOf(
            "{input=Praha}", "{input Praha:Město}", "{input  last:X}", "{inputlast:X}",
            "{input last}", "{input last=Praha}", "{input=Praha:Město", "{Input=a:b}",
        )) none(template)
    }

    // ------- linked choices -------

    @Test fun `a name links choices`() {
        val fields = SnippetFormParser.fields("Vážen{choice osoba:ý|á} {choice Osoba:pane|paní}")
        assertEquals(listOf("osoba", "osoba"), fields.map { it.group })
        assertEquals(listOf("ý", "á"), fields[0].choices)
    }

    @Test fun `a name may hold digits and accents`() =
        assertEquals("oslovení2", only("{choice Oslovení2:a|b}").group)

    @Test fun `a mistyped choice stays as written`() {
        for (template in listOf(
            "{choice :a|b}", "{choice dva slova:a|b}", "{choice a-b:x|y}", "{choice osoba}", "{choice=a:b|c}",
        )) none(template)
    }

    @Test fun `linked choices of different lengths stay as written`() {
        val template = "{choice o:a|b} {choice o:x|y|z} {input:X}"
        assertEquals(listOf("X"), SnippetFormParser.fields(template).map { it.label })
        assertEquals(listOf(Problem.LinkedLengths("o")), SnippetFormParser.problems(template))
    }

    @Test fun `a single option is not taken from a broken link`() =
        none("{choice o:a} {choice o:x|y}")

    // ------- sums -------

    @Test fun `a sum of plain numbers needs no form`() =
        assertEquals("Celkem 14,52.", SnippetFormParser.answerSelfEvident("Celkem {calc:12*1,21}."))

    @Test fun `a sum with a field waits for the form`() {
        val template = "{input:Cena} {calc:Cena*2}"
        assertEquals(template, SnippetFormParser.answerSelfEvident(template))
    }

    @Test fun `a mistyped sum stays as written`() {
        for (template in listOf(
            "{calc}", "{calc:}", "{calc:1+}", "{calc 7:1}", "{calc 22:1}", "{calc x:1}", "{calc :1}",
            "{calc 2}", "{calc:Cena*2}", "{calc:1/0}", "{calc:1", "{calc ٢:1}",
        )) none(template)
    }

    // ------- what the editor warns about -------

    @Test fun `a correct snippet has no problems`() = assertEquals(
        emptyList(),
        SnippetFormParser.problems("{input=1:Počet} {input last:Cena} {calc 2:počet*Cena} {choice o:a|b}{choice o:c|d}")
    )

    @Test fun `an unknown label in a sum is a problem`() = assertEquals(
        listOf(Problem.UnknownLabel("Cenaa")),
        SnippetFormParser.problems("{input:Cena} {calc:Cenaa*2}")
    )

    @Test fun `a sum that cannot be read is a problem`() = assertEquals(
        listOf(Problem.BrokenSum("Cena*")),
        SnippetFormParser.problems("{input:Cena} {calc:Cena*}")
    )

    /** Android's regular expressions differ from the test machine's, so there are none here. */
    @Test fun `the parser and the sums use no regular expression`() {
        for (name in listOf("SnippetFormParser", "SnippetSum")) {
            val source = java.io.File("src/main/java/helium314/keyboard/expander/form/$name.kt").readText()
            for (word in listOf("Regex(", ".toRegex(", "Pattern.compile", "isDigit(", "toInt("))
                assertTrue(word !in source, "$name uses $word")
        }
    }
}
