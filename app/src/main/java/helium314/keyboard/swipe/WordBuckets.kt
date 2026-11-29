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
/**
 * The words sharing one first-and-last letter pair, and what the length gate needs about them.
 *
 * How long a perfect trace of a word would be is a constant of the **word and the layout** — it has
 * nothing to do with the stroke being decoded. It was being recomputed with a `sqrt` per letter for
 * every word in every surviving letter group, on every gesture, which the sample-count sweep showed
 * to be the larger half of the p95 at full vocabulary. Here it is computed once per layout and the
 * gate becomes a subtraction.
 *
 * Filled lazily, so a gesture pays only for the groups it actually reaches.
 */
class LetterBucket internal constructor(val words: List<IndexedWord>) {
    private var layout: KeyMap? = null
    private var lengths = FloatArray(0)

    /**
     * Each word's ideal path length on [keyMap], in the same order as [words].
     *
     * Recomputed when the layout changes — a different keyboard size, a split, one-handed mode —
     * because a stale answer here would judge a stroke against a keyboard that is no longer on
     * screen. Identity comparison, not equality: a `KeyMap` is rebuilt when the layout changes and
     * comparing a few hundred key rectangles per gesture would cost more than it saves.
     */
    internal fun idealLengths(keyMap: KeyMap): FloatArray {
        if (layout === keyMap) return lengths
        if (lengths.size != words.size) lengths = FloatArray(words.size)
        for (i in words.indices) lengths[i] = SwipeScorer.idealPathLength(words[i].word, keyMap)
        layout = keyMap
        return lengths
    }
}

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
    val byFirstThenLast: Map<Char, Map<Char, LetterBucket>>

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
        byFirstThenLast = built.mapValues { (_, byLast) ->
            byLast.mapValues { (_, words) -> LetterBucket(words) }
        }
        sizeByFirst = sizes
    }
}
