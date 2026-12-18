// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.latin.dictionary.Dictionary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * The re-rank, and the promise it must not break.
 *
 * The first two tests are the promise from the assignment: *bez kontextu musí být výsledek stejný
 * jako dnes*. They assert the floats, not the order -- "same order" would pass even if every score
 * had moved, and the scores go downstream into `SuggestedWordInfo`.
 */
class SwipeContextRankerTest {

    private val none = { _: String -> Dictionary.NOT_A_PROBABILITY }

    /** hey best, hello a close second, he far behind. */
    private val candidates = listOf(
        SwipeCandidate("hey", 0.92f),
        SwipeCandidate("hello", 0.90f),
        SwipeCandidate("he", 0.55f),
    )

    @Test fun withoutContextNothingMovesAndNoScoreChanges() {
        val out = SwipeContextRanker.reranked(candidates, hasContext = false) { 255 }

        assertEquals(candidates, out, "the list changed although there was no context")
    }

    @Test fun withNoProbabilityForAnythingNothingMovesEither() {
        val out = SwipeContextRanker.reranked(candidates, hasContext = true, probability = none)

        assertEquals(candidates, out)
    }

    @Test fun aStrongBigramLiftsACloseSecond() {
        val out = SwipeContextRanker.reranked(candidates, hasContext = true) {
            if (it == "hello") 255 else Dictionary.NOT_A_PROBABILITY
        }

        assertEquals("hello", out.first().word, "a strong bigram did not lift a close second")
        assertEquals(listOf("hello", "hey", "he"), out.map { it.word })
    }

    /** Context nudges; it does not rescue. A badly shaped word stays where it belongs. */
    @Test fun aStrongBigramDoesNotRescueABadlyShapedWord() {
        val out = SwipeContextRanker.reranked(candidates, hasContext = true) {
            if (it == "he") 255 else Dictionary.NOT_A_PROBABILITY
        }

        assertEquals("hey", out.first().word, "context rescued a word whose shape was far worse")
    }

    @Test fun aLookupThatThrowsLeavesEverythingAlone() {
        val out = SwipeContextRanker.reranked(candidates, hasContext = true) {
            throw IllegalStateException("the dictionary was closed")
        }

        assertEquals(candidates, out, "a throwing lookup changed the list")
    }

    /** Nothing to re-rank must cost nothing, and must not copy. */
    @Test fun anEmptyOrSingleListIsReturnedAsItIs() {
        val one = listOf(SwipeCandidate("hey", 0.92f))
        assertSame(one, SwipeContextRanker.reranked(one, hasContext = true) { 255 })
        val empty = emptyList<SwipeCandidate>()
        assertSame(empty, SwipeContextRanker.reranked(empty, hasContext = true) { 255 })
    }

    /** A probability of zero is a real answer and must not act like a missing one. */
    @Test fun aZeroProbabilityIsNotTreatedAsMissing() {
        val out = SwipeContextRanker.reranked(
            listOf(SwipeCandidate("hey", 0.90f), SwipeCandidate("hello", 0.90f)),
            hasContext = true,
        ) { if (it == "hello") 128 else 0 }

        assertEquals("hello", out.first().word, "the word with a real probability should lead")
    }
}
