// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.editor

import helium314.keyboard.expander.form.FormField
import helium314.keyboard.expander.form.SnippetFormParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What the insert buttons write has to be read back as what was filled in. */
class PlaceholderTextTest {
    private fun read(text: String): FormField = SnippetFormParser.fields(text).single()

    @Test fun `a question`() {
        assertEquals("{input:Jméno}", PlaceholderText.question(" Jméno ", "", false))
        assertEquals("{input last:Jméno}", PlaceholderText.question("Jméno", "", true))
        val field = read(PlaceholderText.question("Čas: od", "9:00", true)!!)
        assertEquals("9:00", field.default)
        assertEquals("Čas od", field.label)
        assertEquals(true, field.last)
        assertNull(PlaceholderText.question("  ", "x", false))
    }

    @Test fun `braces cannot break it`() {
        assertEquals("a b", read(PlaceholderText.question("{a} b", "", false)!!).label)
        assertEquals(listOf("a", "b/c"), read(PlaceholderText.choice("{a}\nb|c")!!).choices)
    }

    @Test fun `a choice`() {
        assertEquals("{choice:9:00|13:00}", PlaceholderText.choice("9:00\n\n 13:00 \n"))
        assertNull(PlaceholderText.choice("jen jedna"))
    }

    @Test fun `a date`() {
        assertEquals("{date}", PlaceholderText.date("", ""))
        assertEquals("{date+7d}", PlaceholderText.date("", "7"))
        assertEquals("{date-3d:EEEE}", PlaceholderText.date("EEEE", "-3"))
        assertEquals("{date}", PlaceholderText.date("", "0"))
        assertNull(PlaceholderText.date("", "abc"))
        assertNull(PlaceholderText.date("", "99999"))
    }

    @Test fun `a sum`() {
        assertEquals("{calc:Počet*250}", PlaceholderText.sum("Počet × 250", listOf("Počet")))
        assertEquals("{calc:10/4}", PlaceholderText.sum("10÷4", emptyList()))
        assertEquals("{calc:10-4}", PlaceholderText.sum("10 − 4", emptyList()), "a real minus, as the button writes it")
        assertNull(PlaceholderText.sum("Cena*2", listOf("Počet")))
        assertNull(PlaceholderText.sum("2+", emptyList()))
        assertNull(PlaceholderText.sum("", emptyList()))
    }
}
