// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.latin.dictionary.Dictionary

/**
 * Re-ranks a gesture's candidates by how likely each word is after the previous one.
 *
 * ### Why it changes the scores rather than the order
 *
 * `SuggestionResults` is a `TreeSet` ordered by score that drops whatever falls past its capacity,
 * so handing it a re-ordered list would achieve exactly nothing -- it sorts by score again on the
 * way in. The re-rank has to move the number.
 *
 * That also does the truncation for free: [SwipeTyping] decodes wider than the strip shows, hands
 * the whole re-ranked list to `SwipeSuggestions.resultsFrom`, and the `TreeSet` keeps the best
 * three *by adjusted score*. Nothing here needs to cut the list, and nothing downstream needed
 * changing.
 *
 * ### Why multiplicative
 *
 * `adjusted = score * (1 + CONTEXT_WEIGHT * p)`, with `p` zero whenever there is no context, no
 * dictionary or no bigram. With no context every multiplier is exactly `1f`, so the scores are not
 * merely ordered as before -- they are the same floats, bit for bit, and what reaches
 * `SuggestedWordInfo` is unchanged. A fourth weighted term inside [SwipeScorer] would have changed
 * its divisor and moved every score in the app, the goldens included.
 */
object SwipeContextRanker {

    /**
     * How far context may push.
     *
     * At 0.35 a perfect bigram multiplies a score by 1.35, which reorders words whose shapes were
     * close and leaves a clearly better shape alone -- `aStrongBigramDoesNotRescueABadlyShapedWord`
     * pins that end of it. Deliberately not swept: there is no data to sweep against until the
     * counters from F2 have run, so this starts where being wrong is cheap.
     */
    const val CONTEXT_WEIGHT = 0.35f

    /** Binary-dictionary probabilities are 0..255. */
    private const val MAX_PROBABILITY = 255f

    fun reranked(
        candidates: List<SwipeCandidate>,
        hasContext: Boolean,
        probability: (String) -> Int,
    ): List<SwipeCandidate> {
        if (!hasContext || candidates.size < 2) return candidates
        return try {
            var anyKnown = false
            val adjusted = candidates.map { candidate ->
                val p = probability(candidate.word)
                if (p == Dictionary.NOT_A_PROBABILITY || p < 0) candidate
                else {
                    anyKnown = true
                    candidate.copy(
                        score = candidate.score * (1f + CONTEXT_WEIGHT * (p / MAX_PROBABILITY)),
                    )
                }
            }
            // Returning the original list, not an equal copy, when the dictionary knew nothing about
            // any of them: the common case for a language whose dictionary carries no bigrams at all.
            //
            // Sorted even though the TreeSet downstream sorts again, so that a function called
            // "reranked" returns them ranked and can be tested without one. sortedByDescending is
            // stable, so words whose adjusted scores tie keep the decoder's own order.
            if (anyKnown) adjusted.sortedByDescending { it.score } else candidates
        } catch (t: Throwable) {
            // A re-rank is never worth a gesture, let alone the keyboard. Throwable rather than
            // Exception for the same reason SwipeTyping.resultsWith gives.
            SwipeLog.error(TAG, "could not re-rank a gesture by context", t)
            candidates
        }
    }

    private const val TAG = "SwipeContextRanker"
}
