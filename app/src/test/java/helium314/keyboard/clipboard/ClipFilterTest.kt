// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import helium314.keyboard.latin.ClipboardHistoryEntry
import kotlin.test.Test
import kotlin.test.assertEquals

class ClipFilterTest {

    private fun clip(id: Long, text: String?, file: String? = null) =
        ClipboardHistoryEntry(id, id, false, text, file, null)

    private val clips = listOf(
        clip(1, "Příliš žluťoučký kůň"),
        clip(2, "Faktura za prosinec"),
        clip(3, "prosinec, kůň a faktura"),
        clip(4, "kun.png", file = "abc.png"),
        clip(5, null),
    )

    private fun found(query: String) = ClipFilter(clips).search(query).map { it.id }

    @Test fun `a query without diacritics finds text with them`() = assertEquals(listOf(1L), found("prilis"))

    @Test fun `a query with diacritics finds text without them`() =
        assertEquals(listOf(2L, 3L), found("fáktura"))

    @Test fun `case does not matter`() = assertEquals(listOf(1L), found("ŽLUŤ"))

    @Test fun `every word must be there, in any order`() = assertEquals(listOf(3L), found("faktura  kun "))

    @Test fun `images are left out while searching`() = assertEquals(listOf(1L, 3L), found("kun"))

    @Test fun `an empty query shows everything in its order`() =
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), found("  "))

    @Test fun `no match is an empty list`() = assertEquals(emptyList(), found("xyz"))
}
