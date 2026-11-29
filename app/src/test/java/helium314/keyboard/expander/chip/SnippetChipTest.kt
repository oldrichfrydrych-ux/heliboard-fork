// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.chip

import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.TriggerMode
import helium314.keyboard.expander.panel.SnippetPanel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Which snippet the suggestion strip offers while a trigger is being typed, and what the chip
 * reads.
 *
 * A chip is a completion, not a search — that is the whole difference between this and the
 * panel's filter, and most of these tests are about that line.
 */
class SnippetChipTest {
    private val plain: (String) -> String = { it }
    private val dk = Snippet(";dk", "Děkuji", TriggerMode.ON_DELIMITER)
    private val dnes = Snippet(";dnes", "{date}", TriggerMode.ON_DELIMITER)
    private val imm = Snippet(";ok", "Dobře", TriggerMode.IMMEDIATE)

    @Test fun aPrefixOfATriggerOffersThatSnippet() {
        assertEquals(dk, SnippetChip.match(";d", listOf(dk)))
        assertEquals(dk, SnippetChip.match(";", listOf(dk)))
    }

    @Test fun matchingIgnoresCase() {
        assertEquals(dk, SnippetChip.match(";D", listOf(dk)))
    }

    /** A chip is a completion, not a search: the panel is where `contains` belongs. */
    @Test fun aQueryInsideTheTriggerOffersNothing() {
        assertNull(SnippetChip.match("dk", listOf(dk)))
    }

    @Test fun anEmptyQueryOffersNothing() {
        assertNull(SnippetChip.match("", listOf(dk)))
    }

    @Test fun aQueryMatchingNothingOffersNothing() {
        assertNull(SnippetChip.match(";z", listOf(dk, dnes)))
    }

    /** The shortest trigger is the one you are closest to finishing. */
    @Test fun theShortestMatchingTriggerWins() {
        assertEquals(dk, SnippetChip.match(";d", listOf(dnes, dk)))
    }

    /** Review Focus: an immediate trigger typed in full is about to fire on its own. */
    @Test fun anExactImmediateTriggerOffersNothing() {
        assertNull(SnippetChip.match(";ok", listOf(imm)))
    }

    @Test fun anExactDelimiterTriggerStillOffersItself() {
        assertEquals(dk, SnippetChip.match(";dk", listOf(dk)))
    }

    @Test fun theLabelShowsTheTriggerAndWhatItInserts() {
        assertEquals(";dk → Děkuji", SnippetChip.labelFor(dk, plain))
    }

    @Test fun theLabelResolvesPlaceholders() {
        assertEquals(";dnes → Monday", SnippetChip.labelFor(dnes, { "Monday" }))
    }

    /** Review Focus: the strip is one line and narrow. */
    @Test fun theLabelIsCapped() {
        val long = Snippet(";x", "y".repeat(200), TriggerMode.ON_DELIMITER)
        // the trigger, the separator, and a preview no longer than the panel's
        assertTrue(
            SnippetChip.labelFor(long, plain).length
                <= long.trigger.length + SnippetChip.SEPARATOR.length + SnippetPanel.PREVIEW_MAX_CHARS
        )
    }
}
