// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A form that starts filled in, asks linked choices once and works out sums. */
class SnippetFormPrefillTest {
    @AfterTest fun closeAnyOpenForm() = SnippetFormController.cancel()

    private fun formOf(template: String, last: Map<String, String> = emptyMap()) =
        SnippetForm(template, SnippetFormParser.fields(template), last)

    private fun open(template: String, last: Map<String, String> = emptyMap()) =
        SnippetFormController.open(template, 0, 0, FormTrigger(";a", ";a", ";a", false), last)

    // ------- default and last value -------

    @Test fun `a default is the answer until something is typed`() =
        assertEquals("Z Praha", formOf("Z {input=Praha:Město}").resolved())

    @Test fun `the first letter replaces the whole default`() {
        val form = formOf("{input=Praha:Město}")
        form.type("B"); form.type("rno")
        assertEquals("Brno", form.resolved())
    }

    @Test fun `the first backspace clears the whole default`() {
        val form = formOf("{input=Praha:Město}")
        assertTrue(form.backspace())
        assertEquals("", form.resolved())
    }

    @Test fun `keeping the default lets it be edited`() {
        val form = formOf("{input=Praha:Město}")
        assertTrue(form.isPrefilled)
        form.keep()
        assertFalse(form.isPrefilled)
        form.backspace(); form.type("y")
        assertEquals("Prahy", form.resolved())
    }

    @Test fun `the last value goes before the default`() =
        assertEquals("Brno", formOf("{input last=Praha:Město}", mapOf("Město" to "Brno")).resolved())

    @Test fun `with no last value the default is used`() =
        assertEquals("Praha", formOf("{input last=Praha:Město}").resolved())

    @Test fun `a field that does not say last ignores the last value`() =
        assertEquals("", formOf("{input:Město}", mapOf("Město" to "Brno")).resolved())

    @Test fun `a form that is all filled in still opens on its first field`() {
        assertTrue(open("{input=a:A} {input=b:B}"))
        assertEquals(0, SnippetFormController.current()!!.activeIndex)
        assertEquals("a b", SnippetFormController.finish()!!.template)
    }

    @Test fun `only fields that say last are handed on to be remembered`() {
        open("{input:A} {input last:B}")
        SnippetFormController.onText("1"); SnippetFormController.next(); SnippetFormController.onText("2")
        assertEquals(mapOf("B" to "2"), SnippetFormController.finish()!!.lastValues)
    }

    // ------- linked choices -------

    private val greeting = "Vážen{choice o:ý|á} {choice o:pane|paní} {input:Příjmení}"

    @Test fun `one answer changes every linked choice`() {
        val form = formOf(greeting)
        form.choose(1); form.next(); form.type("Nováková")
        assertEquals("Vážená paní Nováková", form.resolved())
    }

    @Test fun `linked choices are one question`() {
        val form = formOf(greeting)
        assertEquals(2, form.questionCount)
        form.choose(0); form.next()
        assertEquals("Příjmení", form.fields[form.activeIndex].label)
        form.previous()
        assertEquals(0, form.activeIndex)
    }

    @Test fun `the buttons show all the forms together`() =
        assertEquals(listOf("ý · pane", "á · paní"), formOf(greeting).options)

    @Test fun `forms that repeat or are empty are shown once or not at all`() =
        assertEquals(listOf("a", "b"), formOf("{choice o:|x}{choice o:a|b}{choice o:a|b}").options.map { it.removePrefix("x · ") })

    @Test fun `choices without a name stay separate`() {
        val form = formOf("{choice:a|b}{choice:a|b}")
        assertEquals(2, form.questionCount)
        form.choose(1)
        assertEquals("b", form.resolved())
    }

    @Test fun `the last question has nowhere further to go`() {
        val form = formOf("{input:A}{choice o:a|b}{choice o:c|d}")
        form.next(); form.next()
        assertEquals(1, form.activeIndex)
    }

    // ------- sums -------

    @Test fun `a sum uses the answers, wherever it stands`() {
        open("Celkem {calc 2:Počet*Cena} za {input:Počet} ks po {input=10:Cena}")
        SnippetFormController.onText("3")
        assertEquals("Celkem 30,00 za 3 ks po 10", SnippetFormController.finish()!!.template)
    }

    @Test fun `the first of two fields with one label counts`() {
        open("{input=1:A}{input=2:a} {calc:A*10}")
        assertEquals("12 10", SnippetFormController.finish()!!.template)
    }

    @Test fun `Done goes back to a field that needs a number`() {
        open("{input=x:Cena}{input:B} {calc:Cena*2}")
        SnippetFormController.next()
        assertNull(SnippetFormController.finish())
        val form = assertNotNull(SnippetFormController.current())
        assertEquals(0, form.activeIndex)
        assertTrue(form.needsNumber)
        SnippetFormController.onText("5")
        assertFalse(form.needsNumber)
        assertEquals("5 10", SnippetFormController.finish()!!.template)
    }

    @Test fun `a sum that cannot work does not hold the form open`() {
        open("{input=0:A} {calc:1/A} {calc:Nic+1} {calc:A+}")
        assertEquals("0 {calc:1/A} {calc:Nic+1} {calc:A+}", SnippetFormController.finish()!!.template)
    }
}
