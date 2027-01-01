// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import helium314.keyboard.expander.CURSOR_MARKER
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.TriggerMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * What the snippets panel shows, and what tapping a row replaces.
 *
 * Pure on purpose: the panel itself is a view, which this project has no way to test, so every
 * decision it makes lives here instead — which rows appear, what their previews read, and how
 * much of what the user typed an insertion takes back out.
 */
class SnippetPanelTest {
    private val plain: (String) -> String = { it }
    private val dk = Snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
    private val adr = Snippet(";adr", "my address", TriggerMode.ON_DELIMITER)

    @Test fun theQueryIsTheWordBeforeTheCursor() {
        assertEquals(";d", SnippetPanel.query("hello ;d"))
    }

    @Test fun thereIsNoQueryAfterASpace() {
        assertEquals("", SnippetPanel.query("hello "))
        assertEquals("", SnippetPanel.query(""))
    }

    @Test fun theQueryStopsAtAnyWhitespace() {
        assertEquals(";d", SnippetPanel.query("line\n;d"))
        assertEquals(";d", SnippetPanel.query("a\t;d"))
    }

    /**
     * Review, re-graded from minor: an abbreviation in progress ends in a letter or a digit, and
     * taking the trailing run regardless made "ahoj." the query — so tapping a row deleted the
     * word and the full stop the user had just finished. Nothing is in progress here.
     */
    @Test fun thereIsNoQueryAfterPunctuation() {
        assertEquals("", SnippetPanel.query("ahoj."))
        assertEquals("", SnippetPanel.query("ahoj,"))
        assertEquals("", SnippetPanel.query(";"))
    }

    @Test fun aTriggerBeingTypedIsStillTheQuery() {
        assertEquals(";d", SnippetPanel.query("ahoj. ;d"))
        assertEquals(";d2", SnippetPanel.query(";d2"))
    }

    /** A long run of non-whitespace is not a trigger anybody typed; it is a URL or a paste. */
    @Test fun theQueryIsCapped() {
        assertEquals(SnippetPanel.QUERY_MAX_CHARS, SnippetPanel.query("x".repeat(100)).length)
    }

    @Test fun anEmptyQueryShowsEverySnippet() {
        assertEquals(listOf(dk, adr), SnippetPanel.rows(listOf(dk, adr), "", plain).map { it.snippet })
    }

    @Test fun aQueryMatchesTheTriggerOrTheExpansionIgnoringCase() {
        assertEquals(listOf(dk), SnippetPanel.rows(listOf(dk, adr), ";D", plain).map { it.snippet })
        assertEquals(listOf(adr), SnippetPanel.rows(listOf(dk, adr), "ADDRESS", plain).map { it.snippet })
    }

    /** The panel shows the name first, so the name is what people type. */
    @Test fun aRowIsFoundByItsNameAndItsFolder() {
        val named = adr.copy(name = "Home", folder = "Private")
        assertEquals(listOf(named), SnippetPanel.rows(listOf(dk, named), "hom", plain).map { it.snippet })
        assertEquals(listOf(named), SnippetPanel.rows(listOf(dk, named), "priv", plain).map { it.snippet })
    }

    @Test fun aQueryMatchingNothingGivesNoRows() {
        assertEquals(emptyList(), SnippetPanel.rows(listOf(dk, adr), "zzz", plain))
    }

    @Test fun rowsKeepTheStoreOrder() {
        assertEquals(listOf(adr, dk), SnippetPanel.rows(listOf(adr, dk), "", plain).map { it.snippet })
    }

    @Test fun aPreviewHasItsPlaceholdersResolved() {
        val s = Snippet(";d", "on {date}", TriggerMode.ON_DELIMITER)
        assertEquals("on Monday", SnippetPanel.rows(listOf(s), "", { it.replace("{date}", "Monday") }).single().preview)
    }

    /** Review Focus: an empty clipboard resolves to nothing, and the row still renders. */
    @Test fun aPreviewOfAnEmptyPlaceholderIsEmpty() {
        val s = Snippet(";c", "{clipboard}", TriggerMode.ON_DELIMITER)
        assertEquals("", SnippetPanel.rows(listOf(s), "", { "" }).single().preview)
    }

    /** Review Focus: a long or multi-line expansion must not stretch a row. */
    @Test fun aPreviewIsOneLineAndCapped() {
        val s = Snippet(";l", "first\nsecond", TriggerMode.ON_DELIMITER)
        assertEquals("first second", SnippetPanel.rows(listOf(s), "", plain).single().preview)
        val long = Snippet(";x", "y".repeat(200), TriggerMode.ON_DELIMITER)
        assertEquals(SnippetPanel.PREVIEW_MAX_CHARS, SnippetPanel.rows(listOf(long), "", plain).single().preview.length)
    }

    @Test fun aPreviewNeverShowsTheCursorMarker() {
        val s = Snippet(";z", "Dear {cursor}, bye", TriggerMode.ON_DELIMITER)
        assertFalse(SnippetPanel.rows(listOf(s), "", { it.replace("{cursor}", CURSOR_MARKER) })
            .single().preview.contains(CURSOR_MARKER))
    }

    @Test fun anInsertionReplacesExactlyTheQuery() {
        val i = SnippetPanel.insertionFor(dk, ";d", composingLength = 0, plain)
        assertEquals("Děkuji", i.text)
        assertEquals(2, i.committedToReplace)
        assertEquals(0, i.composingToReplace)
    }

    @Test fun anInsertionSplitsTheQueryIntoComposingAndCommitted() {
        // ";d" with "d" still composing: one committed character, one composing
        val i = SnippetPanel.insertionFor(dk, ";d", composingLength = 1, plain)
        assertEquals(1, i.composingToReplace)
        assertEquals(1, i.committedToReplace)
    }

    @Test fun anInsertionWithNoQueryReplacesNothing() {
        val i = SnippetPanel.insertionFor(dk, "", composingLength = 0, plain)
        assertEquals(0, i.committedToReplace)
        assertEquals(0, i.composingToReplace)
    }

    @Test fun anInsertionCarriesTheCursorOffset() {
        val s = Snippet(";z", "Dear {cursor}, bye", TriggerMode.ON_DELIMITER)
        val i = SnippetPanel.insertionFor(s, "", 0, { it.replace("{cursor}", CURSOR_MARKER) })
        assertEquals("Dear , bye", i.text)
        assertEquals(5, i.cursorOffsetFromEnd)
    }
}
