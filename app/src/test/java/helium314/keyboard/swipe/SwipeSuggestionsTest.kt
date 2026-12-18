// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.latin.NgramContext
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Turning the decoder's candidates into what the suggestion strip takes.
 *
 * Two requirements the spec is explicit about, because both fail silently. A candidate's score has
 * to sit above `SUPPRESS_SUGGEST_THRESHOLD`, or the batch path drops it with no sign. And its
 * `sourceDict` has to carry the right locale, because that is what the batch path capitalises
 * through — a wrong locale gives a Turkish dotless i in a Czech sentence, not a crash.
 *
 * Everything downstream of this — dedup, the emoji shuffle, the threshold, the strip — is
 * upstream's and untouched.
 */
class SwipeSuggestionsTest {
    private val context = NgramContext.EMPTY_PREV_WORDS_INFO
    private val czech = Locale.forLanguageTag("cs")

    private fun candidates(vararg words: Pair<String, Float>) =
        words.map { SwipeCandidate(it.first, it.second) }

    @Test fun aCandidateBecomesASuggestion() {
        val results = SwipeSuggestions.resultsFrom(candidates("česky" to 0.9f), context, czech)
        assertEquals(listOf("česky"), results.map { it.word })
    }

    /**
     * The silent failure the spec warns about: the batch path drops anything below
     * `Suggest.SUPPRESS_SUGGEST_THRESHOLD` with no sign that it existed. That constant is private
     * upstream and is `-2000000000`, so the drift-proof way to state the requirement is that no
     * score is ever negative — true for every decoder score, including the worst possible one.
     */
    @Test fun noScoreCanBeSuppressed() {
        val results = SwipeSuggestions.resultsFrom(
            candidates("a" to 0f, "b" to 0.5f, "c" to 1f), context, czech,
        )
        assertEquals(3, results.size)
        assertTrue(results.all { it.score >= 0 })
    }

    /** The other silent failure: capitalisation reads `sourceDict.mLocale`. */
    @Test fun everySuggestionCarriesTheLocaleCapitalisationNeeds() {
        val results = SwipeSuggestions.resultsFrom(candidates("česky" to 0.9f), context, czech)
        assertTrue(results.all { it.sourceDict.mLocale == czech })
    }

    @Test fun theBestCandidateComesFirst() {
        val results = SwipeSuggestions.resultsFrom(
            candidates("second" to 0.5f, "first" to 0.9f, "third" to 0.1f), context, czech,
        )
        assertEquals(listOf("first", "second", "third"), results.map { it.word })
    }

    /** The decoder has already ranked them; the conversion must not reorder or compress them into
     *  a tie, which would hand the ordering to the strip's own comparator. */
    @Test fun distinctCandidateScoresStayDistinct() {
        val results = SwipeSuggestions.resultsFrom(
            candidates("a" to 0.90f, "b" to 0.89f), context, czech,
        )
        assertEquals(2, results.map { it.score }.distinct().size)
    }

    @Test fun noCandidatesGiveAnEmptyResult() {
        assertTrue(SwipeSuggestions.resultsFrom(emptyList(), context, czech).isEmpty())
    }

    /** A gesture that decoded to a word the user cannot have meant is still a word; the strip
     *  decides. What must not happen is a crash on an odd one. */
    @Test fun anOddWordIsConvertedRatherThanRejected() {
        val results = SwipeSuggestions.resultsFrom(candidates("" to 0.5f), context, czech)
        assertEquals(1, results.size)
    }

    // ------- F5: the candidates the strip has no room for -------

    /**
     * The alternatives have to exist before anything can show them.
     *
     * `SuggestionStripView.showMoreSuggestions` declines when there is nothing past the strip, and a
     * gesture used to produce exactly three suggestions -- so the panel would have refused to open
     * and F5 would have been a keystroke that did nothing. F3 already decodes eight and re-ranks all
     * eight; this is the line that stopped throwing five of them away.
     */
    @Test fun everyDecodedCandidateBecomesASuggestion() {
        val eight = (1..8).map { "slovo$it" to (1f - it / 20f) }.toTypedArray()

        val results = SwipeSuggestions.resultsFrom(candidates(*eight), context, czech)

        assertEquals(8, results.size, "the alternatives were thrown away: ${results.map { it.word }}")
    }

    /**
     * And the strip must look exactly as it did. It shows a fixed three from
     * `config_suggestions_count_in_strip` whatever it is given, so the extras are invisible until
     * the user asks -- but the three it does show have to be the same three, in the same order.
     */
    @Test fun theFirstThreeAreUnchangedByTheWidening() {
        val eight = (1..8).map { "slovo$it" to (1f - it / 20f) }.toTypedArray()

        val words = SwipeSuggestions.resultsFrom(candidates(*eight), context, czech).map { it.word }

        assertEquals(listOf("slovo1", "slovo2", "slovo3"), words.take(3))
    }
}
