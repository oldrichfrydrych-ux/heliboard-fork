// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.editor

import android.content.Context
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

/** Placeholders shown as chips: what they are called, and that they are edited as one piece. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "cs")
class ChipsTest {
    private val res = ApplicationProvider.getApplicationContext<Context>().resources
    private fun labels(text: String) = Chips.of(text).map { it.label(res) }

    @Test fun `chips have names a person would use`() {
        assertEquals(listOf("Jméno"), labels("Dobrý den, {input:Jméno},"))
        assertEquals(listOf("Jméno (Petr)"), labels("{input=Petr:Jméno}"))
        assertEquals(listOf("Dnešní datum"), labels("{date}"))
        assertEquals(listOf("Dnešní datum + 7 dní"), labels("{date+7d}"))
        assertEquals(listOf("Dnešní datum − 1 týden"), labels("{date-1w}"))
        assertEquals(listOf("Výběr: 9:00, 13:00"), labels("{choice:9:00|13:00}"))
        assertEquals(listOf("Výpočet: Počet × 250"), labels("{calc:Počet*250}"))
        assertEquals(listOf("Výpočet: (Cena + 20) − Sleva ÷ 2"), labels("{calc:(Cena+20)-Sleva/2}"))
        assertEquals(listOf("Výpočet: −5 + 2 × −3"), labels("{calc:-5+2*-3}"))
        assertEquals(listOf("Čas", "Obsah schránky", "Místo kurzoru"), labels("{time}{clipboard}{cursor}"))
        assertEquals(listOf("Úryvek ;adr"), labels("{snippet:;adr}"))
    }

    @Test fun `what is no placeholder stays text`() {
        assertEquals(emptyList(), labels("{neznámé} {time+1d} {date a {}"))
    }

    @Test fun `a placeholder inside another one is not a second chip`() =
        assertEquals(1, Chips.of("{input:{date} x").size)

    // a | marks the cursor
    private fun value(marked: String) = TextFieldValue(marked.replace("|", ""), TextRange(marked.indexOf('|')))
    private fun after(old: String, new: String) =
        Chips.settle(value(old), value(new)).let { it.text.substring(0, it.selection.start) + "|" + it.text.substring(it.selection.start) }

    @Test fun `backspace behind a chip takes all of it`() =
        assertEquals("Den |, ahoj", after("Den {input:Jméno}|, ahoj", "Den {input:Jméno|, ahoj"))

    @Test fun `delete in front of a chip takes all of it`() =
        assertEquals("Den |, ahoj", after("Den |{input:Jméno}, ahoj", "Den |input:Jméno}, ahoj"))

    @Test fun `a deletion that reaches into a chip takes the chip too`() =
        assertEquals("De| b", after("Den {date}| b", "De|ate} b"))

    @Test fun `typing beside a chip leaves it alone`() {
        assertEquals("{date}x|", after("{date}|", "{date}x|"))
        assertEquals("x|{date}", after("|{date}", "x|{date}"))
    }

    @Test fun `the cursor steps over a chip`() {
        assertEquals("a |{date} b", after("a {date}| b", "a {date|} b"))
        assertEquals("a {date}| b", after("a |{date} b", "a {|date} b"))
    }

    @Test fun `a selection takes whole chips`() {
        val old = TextFieldValue("a {date} b", TextRange(0, 2))
        assertEquals(TextRange(0, 8), Chips.settle(old, old.copy(selection = TextRange(0, 5))).selection)
    }

    @Test fun `a placeholder that is written by hand becomes a chip`() {
        val typed = Chips.settle(value("{date|"), value("{date}|"))
        assertEquals("{date}", typed.text)
        assertEquals(1, Chips.of(typed.text).size)
    }

    @Test fun `putting one in replaces the selection`() {
        val value = TextFieldValue("ahoj světe", TextRange(5, 10))
        val put = Chips.insert(value, "{clipboard}")
        assertEquals("ahoj {clipboard}", put.text)
        assertEquals(TextRange(16), put.selection)
    }

    @Test fun `there is one place for the cursor and it moves`() {
        assertEquals("ab{cursor}", Chips.insertCursorPlace(TextFieldValue("a{cursor}b", TextRange(10))).text)
        assertEquals("a{cursor}b", Chips.insertCursorPlace(TextFieldValue("ab", TextRange(1))).text)
    }
}
