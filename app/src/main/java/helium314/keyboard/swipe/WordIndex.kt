// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

/** A word the decoder can offer, with how likely it is before any gesture is considered.
 *  [prior] is `0f..1f`, computed within its source dictionary. [languages] is a bit per language,
 *  read through [WordIndex.languagesOf]. [offensive] words are in the index and left out of what is
 *  offered while the user blocks them, so changing that setting needs no new walk. */
data class IndexedWord(
    val word: String,
    val prior: Float,
    val languages: Int = 0,
    val offensive: Boolean = false,
)

/**
 * The decoder's vocabulary, in memory. [SourcedIndex] is what is stored and what this comes from.
 *
 * Geometry-free -- words and priors -- so rotation, one-handed mode, split and keyboard height do
 * not invalidate it.
 */
class WordIndex(
    val words: List<IndexedWord>,
    private val languages: List<String> = emptyList(),
    /** The prior for a word only the user has: what rank [LEARNED_RANK] of the largest dictionary
     *  gets. */
    val learnedPrior: Float = 1f,
) {
    /** The languages of the dictionaries holding [word]; empty where that is not known. */
    fun languagesOf(word: IndexedWord): List<String> =
        languages.filterIndexed { i, _ -> i < Int.SIZE_BITS && word.languages and (1 shl i) != 0 }

    /** This vocabulary plus those of [learned] it lacks, each at [learnedPrior]. */
    fun withLearned(learned: List<String>): WordIndex {
        if (learned.isEmpty()) return this
        val known = words.mapTo(HashSet(words.size * 2)) { it.word }
        val added = learned.filter(known::add).map { IndexedWord(it, learnedPrior) }
        if (added.isEmpty()) return this
        return WordIndex((words + added).sortedWith(IndexBuilder.BEST_PRIOR_FIRST), languages, learnedPrior)
    }

    companion object {
        /** A ceiling on the declared word count. Anything past it is a corrupt header, not a
         *  vocabulary -- and allocating for it throws `OutOfMemoryError`. */
        const val MAX_WORDS = 4 * IndexBuilder.DEFAULT_CAP

        /** Common enough to win a close call, not enough to beat everyday words. A judgement: no
         *  recording contains learned words, so it could not be tuned. */
        const val LEARNED_RANK = 1000

        val EMPTY = WordIndex(emptyList())
    }
}
