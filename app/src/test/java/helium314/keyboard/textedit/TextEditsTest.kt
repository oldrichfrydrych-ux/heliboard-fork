// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import kotlin.test.Test
import kotlin.test.assertEquals

class TextEditsTest {

    private fun accents(expected: String, text: String) = assertEquals(expected, withoutAccents(text))
    private fun spaces(expected: String, text: String) = assertEquals(expected, withTidySpaces(text))

    @Test fun `Czech loses its accents and keeps its case`() =
        accents("Prilis zlutoucky KUN upel dabelske ody", "Příliš žluťoučký KŮŇ úpěl ďábelské ódy")

    @Test fun `accents written as separate marks go too`() = accents("prilis", "pr\u030Ci\u0301lis\u030C")

    @Test fun `Greek and Cyrillic lose their marks`() = accents("αι", "άϊ")

    @Test fun `letters that are not a letter with a mark stay`() = accents("łßøđ", "łßøđ")

    @Test fun `scripts whose marks are vowels stay as they are`() {
        accents("हिन्दी", "हिन्दी")
        accents("한국어", "한국어")
        accents("がぎ", "がぎ")
        accents("שָׁלוֹם", "שָׁלוֹם")
    }

    @Test fun `emoji and digits stay`() = accents("2️⃣ 👩‍🚀 e", "2️⃣ 👩‍🚀 é")

    @Test fun `runs of spaces, tabs and non-breaking spaces become one space`() =
        spaces("a b c d", "a  b\t c\u00A0\u202F d")

    @Test fun `one non-breaking space becomes an ordinary one`() = spaces("v Praze", "v\u00A0Praze")

    @Test fun `spaces around line breaks go, the breaks stay`() = spaces("a\nb\nc", "a  \n\t b \r\nc")

    @Test fun `at most one blank line is left`() = spaces("a\n\nb", "a\n \n\n\nb")

    @Test fun `zero-width characters go`() = spaces("slovo", "slo\u200Bvo\uFEFF")

    @Test fun `joiners inside emoji stay`() = spaces("👩‍🚀 a", "👩‍🚀  a")

    @Test fun `a space at the edge of the selection stays, as one`() = spaces(" a b ", "   a b\t ")

    @Test fun `a break at the edge stays a break`() = spaces("\na\n", " \n a \n ")
}
