// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import helium314.keyboard.expander.form.SnippetSum.Result
import kotlin.test.Test
import kotlin.test.assertEquals

class SnippetSumTest {
    private fun sum(text: String, vararg fields: Pair<String, String>, decimals: Int? = null): Result =
        SnippetSum.work(text, decimals) { label -> fields.firstOrNull { it.first.equals(label, true) }?.second }

    private fun gives(expected: String, text: String, vararg fields: Pair<String, String>, decimals: Int? = null) =
        assertEquals(Result.Value(expected), sum(text, *fields, decimals = decimals), text)

    @Test fun `the four operations`() {
        gives("5", "2+3"); gives("-1", "2-3"); gives("6", "2*3"); gives("2,5", "5/2")
    }

    @Test fun `multiplication goes before addition and brackets before both`() {
        gives("14", "2+3*4"); gives("20", "(2+3)*4"); gives("1", "10-6-3"); gives("2", "12/3/2")
    }

    @Test fun `a minus may stand before a number or a bracket`() {
        gives("-6", "2*-3"); gives("-5", "-(2+3)")
    }

    @Test fun `spaces do not matter`() = gives("5", " 2 + 3 ")

    @Test fun `fields are read by label`() =
        gives("300", "Počet*Cena za kus", "Počet" to "3", "Cena za kus" to "100")

    @Test fun `a label is upper or lower case alike`() = gives("4", "cena*2", "Cena" to "2")

    @Test fun `a label may hold digits after its first letter`() = gives("4", "Cena2*2", "Cena2" to "2")

    @Test fun `a decimal comma and a decimal point both work`() {
        gives("2,5", "A+1", "A" to "1,5"); gives("2,5", "A+1", "A" to "1.5"); gives("2,5", "1.5+1")
    }

    @Test fun `spaces between thousands are read`() {
        gives("12001", "A+1", "A" to "12 000")
        gives("1234568,5", "A+1", "A" to "1\u00A0234\u202F567,5")
        gives("1500", "1 000+500")
    }

    @Test fun `an answer may have spaces around it and a sign`() {
        gives("-4", "A+1", "A" to " -5 "); gives("6", "A+1", "A" to "+5")
    }

    @Test fun `at most two places and no zeros at the end`() {
        gives("3,33", "10/3"); gives("2,5", "2,50"); gives("100", "100,00"); gives("0", "0,001")
    }

    @Test fun `fixed places are always written`() {
        gives("2,50", "5/2", decimals = 2); gives("3", "2,5", decimals = 0); gives("3,3333", "10/3", decimals = 4)
        gives("0,00", "0", decimals = 2)
    }

    @Test fun `halves round away from zero`() {
        gives("0,13", "0,125"); gives("-0,13", "-0,125")
    }

    @Test fun `it counts in decimal`() {
        gives("0,3", "0,1+0,2"); gives("10", "10/3*3"); gives("1,01", "1,005")
    }

    @Test fun `large numbers are written out`() = gives("1000000000000", "1000000*1000000")

    @Test fun `an answer that is not a number names its field`() {
        for (answer in listOf("", "tři", "100 Kč", "1,2,3", "1 00", "5,", ",5", "١٢", "1e5", "0x1", "--1"))
            assertEquals(Result.NotANumber("Cena"), sum("Cena*2", "Cena" to answer), answer)
    }

    @Test fun `the first field that is not a number is named`() =
        assertEquals(Result.NotANumber("B"), sum("A+B+C", "A" to "1", "B" to "x", "C" to "y"))

    @Test fun `an unknown label wins over a field that is not a number`() =
        assertEquals(Result.UnknownLabel("Nic"), sum("A+Nic", "A" to "x"))

    @Test fun `a missing number does not look like a division by zero`() =
        assertEquals(Result.NotANumber("A"), sum("10/(A-1)", "A" to "x"))

    @Test fun `what cannot be worked out is broken`() {
        for (text in listOf(
            "", " ", "+", "2+", "*2", "2 3", "(2", "2)", "()", "2**3", "2^3", "1,2,3", "1/0", "1/(2-2)", "A B(",
            "٣+1", "2 x", "=1", "(".repeat(5000), "-".repeat(5000),
        )) assertEquals(Result.Broken, sum(text), text.take(20))
    }
}
