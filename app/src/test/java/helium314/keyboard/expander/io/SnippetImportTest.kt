// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.io

import helium314.keyboard.expander.Snippet
import kotlin.test.Test
import kotlin.test.assertEquals

class SnippetImportTest {
    private val stored = listOf(Snippet(";adr", "Adresa"))

    @Test fun `a new trigger is added`() =
        assertEquals(
            listOf(Snippet(";zj", "Z")),
            SnippetImport.merge(stored, listOf(Snippet(";zj", "Z"))).added)

    @Test fun `a duplicate is skipped and names what holds it`() {
        val result = SnippetImport.merge(stored, listOf(Snippet(";adr", "jiná")))
        assertEquals(emptyList(), result.added)
        assertEquals(listOf(Skipped(";adr", SkipReason.DUPLICATE_TRIGGER, "Adresa")), result.skipped)
    }

    /** Matching ignores case, so this one would shadow the stored snippet rather than join it. */
    @Test fun `a duplicate differing only in case is skipped`() =
        assertEquals(
            listOf(Skipped(";ADR", SkipReason.DUPLICATE_TRIGGER, "Adresa")),
            SnippetImport.merge(stored, listOf(Snippet(";ADR", "jiná"))).skipped)

    /** The second collides with what this same import has already added, not with the store. */
    @Test fun `the same trigger twice in one file lands once`() {
        val result = SnippetImport.merge(
            emptyList(), listOf(Snippet(";a", "první"), Snippet(";a", "druhá")))
        assertEquals(listOf(Snippet(";a", "první")), result.added)
        assertEquals(listOf(Skipped(";a", SkipReason.DUPLICATE_TRIGGER, "první")), result.skipped)
    }

    @Test fun `a blank trigger is skipped and labelled by its text`() =
        assertEquals(
            listOf(Skipped("nějaký text", SkipReason.BLANK_TRIGGER)),
            SnippetImport.merge(stored, listOf(Snippet("  ", "nějaký text"))).skipped)

    @Test fun `a record blank in both is labelled with an ellipsis`() =
        assertEquals(
            listOf(Skipped("…", SkipReason.BLANK_TRIGGER)),
            SnippetImport.merge(stored, listOf(Snippet(" ", " "))).skipped)

    @Test fun `a blank expansion is skipped`() =
        assertEquals(
            listOf(Skipped(";x", SkipReason.BLANK_EXPANSION)),
            SnippetImport.merge(stored, listOf(Snippet(";x", " "))).skipped)

    @Test fun `file order is kept`() =
        assertEquals(
            listOf(";a", ";b", ";c"),
            SnippetImport.merge(
                emptyList(),
                listOf(Snippet(";a", "1"), Snippet(";b", "2"), Snippet(";c", "3")))
                .added.map { it.trigger })

    @Test fun `an empty file adds and skips nothing`() =
        assertEquals(
            ImportResult(emptyList(), emptyList()),
            SnippetImport.merge(stored, emptyList()))

    @Test fun `existing snippets are not in the added list`() =
        assertEquals(1, SnippetImport.merge(stored, listOf(Snippet(";zj", "Z"))).added.size)
}
