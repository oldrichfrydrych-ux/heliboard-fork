// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

/**
 * The index grouped by the first and last letter of each word.
 *
 * **Why this exists.** Replaying 11 872 recorded gestures showed the two cheap gates removing 97 %
 * of the index between them — and costing 45-52 ns per word to do it, because both walked every
 * word in the vocabulary. That walk is the dominant term of a decode and it grows with the
 * vocabulary: at the planned 150 000-word cap it alone projects past the whole 50 ms budget on a
 * phone.
 *
 * Both gates read nothing but a word's first and last letter. So one distance test per *letter*
 * answers for every word beginning with it, and the 97 % is rejected in a few dozen tests instead
 * of 150 000. The decoder's results do not change at all: the same words are rejected, by the same
 * gates, for the same reasons — only the order of the search changes.
 *
 * Built once per index, not once per decode; it depends on the words alone, never on the layout.
 * Words shorter than two letters are counted in [tooShort] rather than bucketed, since no gesture
 * can produce them.
 */
class WordBuckets(index: WordIndex) {

    /** Words of one letter or none, which no gate ever needs to see. Kept as a count so a stage
     *  histogram can still account for every word in the index. */
    val tooShort: Int

    /** How many words are bucketed, which is the index minus [tooShort]. */
    val size: Int

    /**
     * First letter, then last letter, then the words with that pair — both lowercased, because
     * [KeyMap] lowercases every character it is asked about. A bucket keyed on the word's own case
     * would be a bucket no gate ever tests, and those words would silently never be candidates.
     *
     * Insertion order is the index's own order, so a bucket is still most-probable-first.
     */
    val byFirstThenLast: Map<Char, Map<Char, List<IndexedWord>>>

    /** How many words each first-letter group holds. A group rejected by the first-key gate still
     *  has to be counted for a stage histogram, and summing its sub-buckets on every rejection
     *  would put per-word work back into the path bucketing exists to empty. */
    val sizeByFirst: Map<Char, Int>

    init {
        var short = 0
        var bucketed = 0
        val built = LinkedHashMap<Char, LinkedHashMap<Char, MutableList<IndexedWord>>>()
        val sizes = LinkedHashMap<Char, Int>()
        for (word in index.words) {
            if (word.word.length < 2) {
                short++
                continue
            }
            val first = word.word.first().lowercaseChar()
            built.getOrPut(first) { LinkedHashMap() }
                .getOrPut(word.word.last().lowercaseChar()) { ArrayList() }
                .add(word)
            sizes[first] = (sizes[first] ?: 0) + 1
            bucketed++
        }
        tooShort = short
        size = bucketed
        byFirstThenLast = built
        sizeByFirst = sizes
    }
}
