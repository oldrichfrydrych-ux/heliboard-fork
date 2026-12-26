// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.IndexBuilder
import helium314.keyboard.swipe.IndexedWord
import helium314.keyboard.swipe.WordIndex

/**
 * The prior that shipped until 2026-12-26: an even rank within each source, in which words of equal
 * frequency were ordered by a hash.
 *
 * Kept out of the app and only for measuring: it is the control a comparison has to reproduce, and
 * the order [SwipeHarness.indexFrom] has always given a recording's own words.
 */
object RankPrior {
    fun of(words: List<Pair<String, Int>>): List<IndexedWord> {
        val size = words.size
        return words.sortedWith(IndexBuilder.BEST_FIRST).mapIndexed { rank, (word, _) ->
            IndexedWord(word, if (size == 1) 1f else 1f - rank.toFloat() / (size - 1))
        }
    }

    /** One index from several sources, a word in two of them keeping its higher prior. */
    fun merge(sources: List<List<IndexedWord>>, cap: Int): WordIndex {
        val best = HashMap<String, Float>()
        for (word in sources.flatten()) best.merge(word.word, word.prior, ::maxOf)
        return WordIndex(best.map { IndexedWord(it.key, it.value) }
            .sortedWith(IndexBuilder.BEST_PRIOR_FIRST).take(cap))
    }
}
