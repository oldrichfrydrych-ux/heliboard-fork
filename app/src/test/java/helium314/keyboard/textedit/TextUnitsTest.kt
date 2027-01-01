// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Which word and which sentence the cursor is in. A `|` marks the cursor. */
class TextUnitsTest {
    private fun sentence(marked: String) = find(marked, ::sentenceAt)
    private fun word(marked: String) = find(marked, ::wordAt)
    private fun find(marked: String, unit: (String, Int) -> IntRange?): String? {
        val text = marked.replace("|", "")
        return unit(text, marked.indexOf('|'))?.let(text::substring)
    }

    @Test fun `the sentence around the cursor`() {
        assertEquals("Druhá věta je tu.", sentence("První. Druhá vě|ta je tu. Třetí."))
        assertEquals("První.", sentence("|První. Druhá."))
        assertEquals("Jde to?", sentence("Ano! Jde| to? Ne."))
        assertEquals("bez tečky", sentence("bez teč|ky"))
    }

    @Test fun `after the end it is the sentence just written`() {
        assertEquals("Druhá.", sentence("První. Druhá.|"))
        assertEquals("Druhá.", sentence("První. Druhá. |"))
        assertEquals("Druhá.", sentence("První. Druhá.\n\n|"))
    }

    @Test fun `a line is an end too`() {
        assertEquals("druhý řádek", sentence("první řádek\ndruhý| řádek\ntřetí"))
        assertEquals("první řádek", sentence("první řádek|\ndruhý"))
    }

    @Test fun `a date, a number and an abbreviation do not end it`() {
        assertEquals("Přijdu 31. 12. ve 3.30 hod. odpoledne.", sentence("Ahoj. Přijdu 31.| 12. ve 3.30 hod. odpoledne. Čau."))
        assertEquals("Vezmi např. dort.", sentence("Vezmi např. do|rt. Díky."))
        assertEquals("Viz www.seznam.cz a dost.", sentence("Viz www.sez|nam.cz a dost."))
    }

    @Test fun `closing marks belong to it`() {
        assertEquals("„Jdeš?“", sentence("„Jd|eš?“ Zeptal se."))
        assertEquals("Fakt?!", sentence("Fa|kt?! Jo."))
        assertEquals("Hm...", sentence("H|m... Dobře."))
    }

    @Test fun `nothing written is no sentence and no word`() {
        assertNull(sentence("|"))
        assertNull(sentence("  \n |"))
        assertNull(word(" |  "))
        assertNull(word("... |"))
    }

    @Test fun `the word around the cursor, or the one before it`() {
        assertEquals("krásný", word("Dnes je krá|sný den"))
        assertEquals("den", word("Dnes je krásný den |"))
        assertEquals("den", word("krásný den. |"))
        assertEquals("ahoj", word("(ah|oj), světe"))
        assertEquals("jan@example.com", word("piš na jan@exam|ple.com."))
        assertEquals("Dnes", word("|Dnes je"))
        assertEquals("je", word("Dnes |je"))
    }
}
