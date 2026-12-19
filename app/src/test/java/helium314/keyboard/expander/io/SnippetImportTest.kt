// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.io

import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.TriggerMode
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

    // --- fixes from the whole-branch review -----------------------------------------------

    @Test fun `a trimmed trigger is what gets added`() =
        assertEquals(";a", SnippetImport.merge(stored, listOf(Snippet(" ;a ", "b"))).added.single().trigger)

    /** The report is one record per line, and the holder's text goes on that line. A signature
     *  with newlines in it would turn the report into a wall of text on the commonest path of
     *  all: importing the file you just exported. */
    @Test fun `the holder's text is flattened and shortened in the report`() {
        val long = listOf(Snippet(";adr", "Řádek jedna\nŘádek dva a ještě mnohem víc textu"))
        assertEquals(
            "Řádek jedna Řádek dv",
            SnippetImport.merge(long, listOf(Snippet(";adr", "jiná"))).skipped.single().heldBy)
    }

    /**
     * An immediate trigger another trigger starts with can never fire: the longer one wins the
     * keystroke. The editor refuses to save one; an import cannot refuse without throwing the
     * user's text away, so it lowers the mode and says so.
     */
    @Test fun `an immediate trigger that could never fire is lowered and reported`() {
        val result = SnippetImport.merge(
            emptyList(),
            listOf(Snippet(";a", "1", TriggerMode.IMMEDIATE), Snippet(";ab", "2")))
        assertEquals(listOf(";a", ";ab"), result.added.map { it.trigger })
        assertEquals(TriggerMode.ON_DELIMITER, result.added.first().mode)
        assertEquals(listOf(";a"), result.demoted)
    }

    @Test fun `an immediate trigger ending in punctuation is lowered too`() {
        val result = SnippetImport.merge(emptyList(), listOf(Snippet(";a!", "1", TriggerMode.IMMEDIATE)))
        assertEquals(TriggerMode.ON_DELIMITER, result.added.single().mode)
        assertEquals(listOf(";a!"), result.demoted)
    }

    @Test fun `an immediate trigger that can fire keeps its mode`() {
        val result = SnippetImport.merge(emptyList(), listOf(Snippet(";zj", "1", TriggerMode.IMMEDIATE)))
        assertEquals(TriggerMode.IMMEDIATE, result.added.single().mode)
        assertEquals(emptyList(), result.demoted)
    }
}
