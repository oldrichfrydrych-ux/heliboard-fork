// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.Usage
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What the panel shows and in what order, once snippets have names, folders and a history.
 *
 * The panel is a view and this project cannot test a view, so the view decides nothing: it asks for
 * an order and a filter and draws the answer. That is the whole reason these are separate pure
 * functions rather than logic inside the list adapter.
 */
class SnippetPanelOrderTest {

    private fun s(trigger: String, folder: String = "") =
        Snippet(trigger = trigger, expansion = "x", folder = folder)

    @Test fun theMostUsedComesFirst() {
        val snippets = listOf(s(";a"), s(";b"), s(";c"))
        val usage = mapOf(";b" to Usage(count = 9, lastUsed = 1), ";a" to Usage(count = 2, lastUsed = 1))

        val order = SnippetPanel.ordered(snippets, usage).map { it.trigger }

        assertEquals(listOf(";b", ";a", ";c"), order)
    }

    @Test fun equalCountsAreBrokenByWhatWasUsedLast() {
        val snippets = listOf(s(";a"), s(";b"))
        val usage = mapOf(";a" to Usage(count = 3, lastUsed = 1000), ";b" to Usage(count = 3, lastUsed = 9000))

        val order = SnippetPanel.ordered(snippets, usage).map { it.trigger }

        assertEquals(listOf(";b", ";a"), order)
    }

    /**
     * A fresh install has every count at zero. Without the last tie-break the order would come from
     * whatever the map iterated, and the list would shuffle between openings for no reason the user
     * could see.
     */
    @Test fun snippetsNeverUsedKeepAStableOrder() {
        val snippets = listOf(s(";zebra"), s(";alfa"), s(";beta"))

        val once = SnippetPanel.ordered(snippets, emptyMap()).map { it.trigger }
        val twice = SnippetPanel.ordered(snippets.reversed(), emptyMap()).map { it.trigger }

        assertEquals(listOf(";alfa", ";beta", ";zebra"), once)
        assertEquals(once, twice, "the same snippets came back in a different order")
    }

    /** Matching ignores case, so a count recorded under one case must still order the snippet. */
    @Test fun theOrderFindsACountStoredInAnotherCase() {
        val snippets = listOf(s(";a"), s(";B"))
        val usage = mapOf(";b" to Usage(count = 5, lastUsed = 1))

        assertEquals(listOf(";B", ";a"), SnippetPanel.ordered(snippets, usage).map { it.trigger })
    }

    // ------- folders -------

    @Test fun afolderShowsOnlyItsOwn() {
        val snippets = listOf(s(";a", folder = "Práce"), s(";b", folder = "Osobní"), s(";c"))

        val filtered = SnippetPanel.inFolder(snippets, "Práce").map { it.trigger }

        assertEquals(listOf(";a"), filtered)
    }

    @Test fun noFolderMeansEverything() {
        val snippets = listOf(s(";a", folder = "Práce"), s(";b"))

        assertEquals(2, SnippetPanel.inFolder(snippets, "").size)
    }

    @Test fun theChipRowListsTheFoldersThatExistWithoutTheBlankOne() {
        val snippets = listOf(s(";a", folder = "Práce"), s(";b"), s(";c", folder = "Osobní"), s(";d", folder = "Práce"))

        assertEquals(listOf("Osobní", "Práce"), SnippetPanel.folders(snippets))
    }

    @Test fun thereAreNoFoldersWhenNobodyUsesThem() {
        assertEquals(emptyList(), SnippetPanel.folders(listOf(s(";a"), s(";b"))))
    }
}
