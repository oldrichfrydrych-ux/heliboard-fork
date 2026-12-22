// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.tools.dict

import helium314.keyboard.latin.makedict.FusionDictionary

/**
 * How a built table did against a held-out set of real pairs.
 *
 * [nonEmptyRate] is the share of held-out pairs where the table offered *any* successor, right or
 * wrong -- the thing that is broken today, when the Czech strip is simply empty. [top1] and [top3]
 * are the share where the pair's own successor came back first, or in the first three.
 */
data class Score(val nonEmptyRate: Double, val top1: Double, val top3: Double, val pairs: Int)

/**
 * Scores [table] against [heldOut], both read back from combined files.
 *
 * The held-out set is a dictionary's own `(word, successor)` pairs, not running text: the user
 * history export has no sentences in it, only what it learned. Every pair counts in the denominator,
 * including one whose first word the table has never seen -- a word the table cannot answer for is a
 * miss. Dropping it would make the headline rate measure only the words that already worked.
 */
fun evaluate(table: FusionDictionary, heldOut: FusionDictionary): Score {
    val successors: Map<String, List<String>> = table.associate { word ->
        word.mWord to word.bigrams.orEmpty()
            .sortedByDescending { it.mProbabilityInfo.mProbability }
            .map { it.mWord }
    }

    var pairs = 0
    var nonEmpty = 0
    var hits1 = 0
    var hits3 = 0
    for (word in heldOut) {
        for (bigram in word.bigrams.orEmpty()) {
            pairs++
            // The device resolves the previous word with tryLowerCaseSearch, so a sentence-initial
            // capital finds the folded entry. Matching exactly would report misses the phone does
            // not make, and understate the rate the mix gets chosen on.
            val offered = (successors[word.mWord] ?: successors[word.mWord.lowercase()]).orEmpty()
            if (offered.isNotEmpty()) nonEmpty++
            if (offered.firstOrNull() == bigram.mWord) hits1++
            if (bigram.mWord in offered.take(3)) hits3++
        }
    }
    if (pairs == 0) return Score(0.0, 0.0, 0.0, 0)
    return Score(
        nonEmptyRate = nonEmpty.toDouble() / pairs,
        top1 = hits1.toDouble() / pairs,
        top3 = hits3.toDouble() / pairs,
        pairs = pairs,
    )
}
