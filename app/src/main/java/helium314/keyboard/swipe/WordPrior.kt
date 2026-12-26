// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.math.ln

/**
 * How a word's frequency in a dictionary becomes its prior, `0f..1f`, before any gesture is seen.
 *
 * Always within one dictionary: each has its own scale, and Czech and English have to stay
 * comparable. Words of equal frequency always get equal priors -- a dictionary has about 250
 * distinct values, so anything else would be ordering common words by accident.
 */
enum class WordPrior {
    /** Falls evenly with the rank, which spends nearly the whole range on the rare tail. */
    SHARED_RANK {
        override fun prior(rank: Int, words: Int, frequency: Int, highest: Int) =
            if (words == 1) 1f else 1f - (rank - 1).toFloat() / (words - 1)
    },

    /** Falls with the logarithm of the rank, so the range goes to the words people use. */
    LOG_RANK {
        override fun prior(rank: Int, words: Int, frequency: Int, highest: Int) =
            if (words == 1) 1f else (1.0 - ln(rank.toDouble()) / ln(words.toDouble())).toFloat()
    },

    /** The dictionary's own number against its highest, trusting the scale its author chose. */
    FREQUENCY {
        override fun prior(rank: Int, words: Int, frequency: Int, highest: Int) =
            frequency.toFloat() / highest
    };

    /** [rank] counts from 1 and is shared: one more than the number of more frequent words. */
    protected abstract fun prior(rank: Int, words: Int, frequency: Int, highest: Int): Float

    /** The prior for each frequency, given how many words the dictionary has at each. */
    fun byFrequency(counts: IntArray): FloatArray {
        val priors = FloatArray(counts.size)
        val words = counts.sum()
        val highest = counts.indexOfLast { it > 0 }
        var rank = 1
        for (frequency in highest downTo 0) {
            if (counts[frequency] == 0) continue
            priors[frequency] = prior(rank, words, frequency, highest)
            rank += counts[frequency]
        }
        return priors
    }

    companion object {
        /** What the keyboard uses. The measurement that chose it is in
         *  `docs/superpowers/notes/2026-12-26-swipe-word-frequency.md`. */
        val SHIPPED = FREQUENCY
    }
}
