// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * How often each snippet is used, counted without touching the snippet store.
 *
 * The constraint the assignment sets is the whole reason this exists as its own thing:
 * `SnippetStore` keeps every snippet as one JSON string in one preference, so a count inside
 * `Snippet` would re-serialise all of them on every expansion -- and, worse, invalidate the snapshot
 * cache that the immediate-trigger gate reads on every keystroke, and set off the preference change
 * listener that F1's automatic backup schedules from.
 *
 * So counting happens in memory and lands in a file of its own. Everything with a rule in it is pure
 * and tested here; the file I/O is the thin part.
 */
class SnippetUsageTest {

    @AfterTest fun clear() = SnippetUsage.resetForTest()

    @Test fun anExpansionIsCounted() {
        SnippetUsage.onExpanded(";adr", now = 1000)

        assertEquals(Usage(count = 1, lastUsed = 1000), SnippetUsage.pendingFor(";adr"))
    }

    @Test fun repeatedExpansionsAddUpAndKeepTheLatestTime() {
        SnippetUsage.onExpanded(";adr", now = 1000)
        SnippetUsage.onExpanded(";adr", now = 5000)

        assertEquals(Usage(count = 2, lastUsed = 5000), SnippetUsage.pendingFor(";adr"))
    }

    /** Triggers are unique ignoring case and are matched ignoring case, so the count has to be too,
     *  or `;ADR` and `;adr` would each have half of one snippet's history. */
    @Test fun theCaseTheUserTypedDoesNotSplitTheCount() {
        SnippetUsage.onExpanded(";adr", now = 1000)
        SnippetUsage.onExpanded(";ADR", now = 2000)

        assertEquals(2, SnippetUsage.pendingFor(";adr")?.count)
    }

    @Test fun nothingIsPendingForASnippetNeverUsed() {
        assertNull(SnippetUsage.pendingFor(";nope"))
    }

    // ------- the merge, which is what a flush does -------

    @Test fun aDeltaAddsToWhatWasStored() {
        val stored = mapOf(";adr" to Usage(count = 7, lastUsed = 1000))

        val merged = SnippetUsage.merged(stored, mapOf(";adr" to Usage(count = 2, lastUsed = 9000)))

        assertEquals(Usage(count = 9, lastUsed = 9000), merged[";adr"])
    }

    /** A flush must never move a timestamp backwards -- two keyboard processes can be alive at once. */
    @Test fun anOlderDeltaDoesNotPullTheTimestampBack() {
        val stored = mapOf(";adr" to Usage(count = 7, lastUsed = 9000))

        val merged = SnippetUsage.merged(stored, mapOf(";adr" to Usage(count = 1, lastUsed = 1000)))

        assertEquals(Usage(count = 8, lastUsed = 9000), merged[";adr"])
    }

    @Test fun entriesOnEitherSideAloneSurvive() {
        val merged = SnippetUsage.merged(
            mapOf(";a" to Usage(1, 1000)),
            mapOf(";b" to Usage(1, 2000)),
        )

        assertEquals(setOf(";a", ";b"), merged.keys)
    }

    // ------- editing a snippet -------

    /**
     * A renamed trigger keeps its history. Losing it would quietly punish tidying up, and the
     * panel's order would lie for weeks afterwards.
     */
    @Test fun aRenamedTriggerCarriesItsCount() {
        val usage = mapOf(";adr" to Usage(count = 12, lastUsed = 1000))

        val after = SnippetUsage.renamed(usage, from = ";adr", to = ";adresa")

        assertEquals(Usage(count = 12, lastUsed = 1000), after[";adresa"])
        assertNull(after[";adr"], "the old trigger was left behind")
    }

    @Test fun renamingOntoAnExistingTriggerAddsTheCountsTogether() {
        val usage = mapOf(";a" to Usage(3, 1000), ";b" to Usage(4, 2000))

        val after = SnippetUsage.renamed(usage, from = ";a", to = ";b")

        assertEquals(Usage(count = 7, lastUsed = 2000), after[";b"])
    }

    @Test fun aDeletedSnippetLosesItsCount() {
        val usage = mapOf(";a" to Usage(3, 1000), ";b" to Usage(4, 2000))

        assertEquals(setOf(";b"), SnippetUsage.without(usage, ";a").keys)
    }
}
