// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.tools.dict

import java.io.Writer
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Writes counted pairs out as a combined-format dictionary, ready for `DictIO.writeBinaryDictionary`.
 *
 * The format is `app/src/test/resources/somelist.combined`: a header line, then one leading space
 * before each `word=` and two before each `bigram=`.
 */
object CombinedEmitter {

    /**
     * No colons and no commas. `CombinedInputOutput.isCombinedDictionary` matches the header against
     * `^dictionary=[^:]+(:[^=]+=[^:]+)*`, and a miss sends the file down the XML path, where the
     * import fails with an error that says nothing about why. A URL with its scheme would also
     * survive, by backtracking, but only by luck -- so the attribution names the host alone.
     */
    const val DESCRIPTION =
        "Czech next-word pairs from OpenSubtitles (opensubtitles.org) and Czech Wikipedia - CC BY-SA"

    /** The dictionary *type*, which is what installs this beside the main dictionary rather than over it. */
    const val TYPE = "ngram"

    /** `MAX_BIGRAM_FREQUENCY`: a bigram's probability is four bits. */
    private const val MAX_STEP = 15

    fun emit(counts: Counts, topK: Int, minUnigramCount: Long, unigramF: Int, out: Writer) {
        val words = counts.unigrams.filterValues { it >= minUnigramCount }

        // Work out the pairs first, because the wordlist follows from them rather than the other way
        // round. Every word written here is a word the keyboard starts believing in, and a word it
        // believes in is a word it stops correcting, so the file carries the words the pairs need
        // and no others. A 3.9 GB subtitle half puts plenty of foreign debris over any sane
        // threshold, and none of it belongs in a Czech dictionary.
        val kept: Map<String, List<Pair<String, Long>>> = words.keys.asSequence()
            .mapNotNull { word ->
                val successors = counts.bigrams[word].orEmpty()
                    .filterKeys { it in words }
                    .entries
                    // By count, then by word, so the same corpus always emits the same file.
                    .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
                    .take(topK)
                    .map { it.key to it.value }
                if (successors.isEmpty()) null else word to successors
            }
            .toMap()
        val participating = (kept.keys + kept.values.flatten().map { it.first }).toSortedSet()

        val date = System.currentTimeMillis() / 1000
        out.write(
            "dictionary=$TYPE:cs,locale=cs,description=$DESCRIPTION,date=$date,version=1\n"
        )
        for (word in participating) {
            out.write(" word=$word,f=$unigramF\n")
            val successors = kept[word] ?: continue
            val strongest = successors.first().second
            for ((successor, count) in successors) {
                out.write("  bigram=$successor,f=${bigramF(count, strongest, unigramF)}\n")
            }
        }
        out.flush()
    }

    /**
     * The `f` that makes the encoder store the step this successor has earned.
     *
     * `f` is an absolute 0..255 frequency, not a rank, and the encoder turns it into one of sixteen
     * steps measured from the *target word's own* unigram (`BinaryDictEncoderUtils.java:571`). So the
     * step is chosen first -- as this successor's share of the strongest one's count, which keeps
     * near-equal successors near-equal and distant ones distant -- and then the `f` that lands in the
     * middle of that step is computed back out of the same arithmetic. A bigram `f` at or below the
     * target's unigram `f` would store step 0 and carry no preference at all.
     */
    private fun bigramF(count: Long, strongest: Long, unigramF: Int): Int {
        val step = floor(MAX_STEP * count.toDouble() / strongest).toInt().coerceIn(0, MAX_STEP)
        val stepSize = (255.0 - unigramF) / (1.5 + MAX_STEP)
        val firstStepStart = 1 + unigramF + stepSize / 2
        return (firstStepStart + (step + 0.5) * stepSize).roundToInt().coerceIn(unigramF + 1, 255)
    }
}
