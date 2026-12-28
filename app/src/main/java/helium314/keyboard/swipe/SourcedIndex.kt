// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.BitSet

/** What one dictionary says: its language, each indexable word with its frequency, and which of those
 *  it marks as possibly offensive. */
class SourceWords(
    val language: String,
    val words: List<Pair<String, Int>>,
    val offensive: Set<String> = emptySet(),
)

/**
 * The vocabulary as it is stored: which dictionaries hold a word, and how frequent each says it is.
 *
 * **Facts, not priors.** A prior is a formula over these, and storing its result would mean walking
 * every dictionary again whenever the formula changed. [index] computes it on load instead.
 *
 * [counts] is how many words each dictionary had at each frequency *before* the merged cap, so a
 * word's prior does not depend on what the cap dropped.
 */
class SourcedIndex private constructor(
    private val languages: List<String>,
    private val counts: List<IntArray>,
    val words: List<String>,
    /** `words.size` rows of one byte per dictionary; 0 where that dictionary lacks the word. */
    private val frequencies: ByteArray,
    /** Rows of [words] that every dictionary holding them marks as offensive. One that does not is
     *  enough to offer the word, as it is when tapping. */
    private val offensive: BitSet,
) {
    val sourceCount: Int get() = languages.size

    /** How frequent dictionary [source] says the word at [word] is, or 0 if it does not hold it. */
    fun frequency(word: Int, source: Int): Int = frequencies[word * sourceCount + source].toInt() and 0xff

    /** The decoder's vocabulary under [formula], best first, at most [cap] words. */
    fun index(formula: WordPrior, cap: Int = Int.MAX_VALUE): WordIndex {
        val priors = counts.map(formula::byFrequency)
        // A bit per language rather than per dictionary, since two can share one. Past 32 languages
        // the rest go unmarked, which reads as "unknown" and not as another language.
        val distinct = languages.distinct()
        val bits = languages.map { language ->
            distinct.indexOf(language).let { if (it < Int.SIZE_BITS) 1 shl it else 0 }
        }
        val out = ArrayList<IndexedWord>(words.size)
        for (i in words.indices) {
            var best = 0f
            var mask = 0
            for (source in 0 until sourceCount) {
                val frequency = frequency(i, source)
                if (frequency == 0) continue
                best = maxOf(best, priors[source][frequency])
                mask = mask or bits[source]
            }
            out.add(IndexedWord(words[i], best, mask, offensive[i]))
        }
        out.sortWith(IndexBuilder.BEST_PRIOR_FIRST)
        return WordIndex(
            if (out.size > cap) ArrayList(out.subList(0, cap)) else out, distinct, learnedPrior(priors),
        )
    }

    /** What rank [WordIndex.LEARNED_RANK] of the largest dictionary gets, or its last word's prior
     *  if it is shorter than that. */
    private fun learnedPrior(priors: List<FloatArray>): Float {
        val largest = counts.indices.maxByOrNull { counts[it].sum() } ?: return 1f
        var remaining = minOf(WordIndex.LEARNED_RANK, counts[largest].sum())
        for (frequency in FREQUENCIES - 1 downTo 0) {
            remaining -= counts[largest][frequency]
            if (remaining <= 0) return priors[largest][frequency]
        }
        return 1f
    }

    /**
     * Writes the index, tagged with [fingerprint].
     *
     * Through a temporary file and a rename: an IME is killed often, and a kill halfway through a
     * direct write leaves a file that can only ever be rejected.
     */
    fun write(file: File, fingerprint: String) {
        require(sourceCount <= 0xff) { "$sourceCount dictionaries do not fit the format" }
        val temp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(temp.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeUTF(fingerprint)
            out.writeByte(sourceCount)
            for (source in languages.indices) {
                out.writeUTF(languages[source])
                for (count in counts[source]) out.writeInt(count)
            }
            out.writeInt(words.size)
            for (i in words.indices) {
                out.writeUTF(words[i])
                out.writeBoolean(offensive[i])
                out.writeByte((0 until sourceCount).count { frequency(i, it) != 0 })
                for (source in 0 until sourceCount) {
                    if (frequency(i, source) == 0) continue
                    out.writeByte(source)
                    out.writeByte(frequency(i, source))
                }
            }
        }
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
    }

    companion object {
        private const val MAGIC = 0x53574950 // "SWIP"

        /** 1 stored a finished prior per word and nothing about where it came from. 2 left offensive
         *  words out, whatever the user's setting. */
        private const val VERSION = 3

        private const val FREQUENCIES = 256

        /** One index from several dictionaries, keeping the [cap] words with the highest priors. */
        fun of(sources: List<SourceWords>, formula: WordPrior, cap: Int): SourcedIndex {
            val counts = sources.map { source ->
                IntArray(FREQUENCIES).also { for ((_, f) in source.words) it[clamp(f)]++ }
            }
            val best = HashMap<String, Float>()
            sources.forEachIndexed { i, source ->
                val priors = formula.byFrequency(counts[i])
                for ((word, frequency) in source.words) {
                    val prior = priors[clamp(frequency)]
                    val current = best[word]
                    if (current == null || prior > current) best[word] = prior
                }
            }
            val words = best.map { IndexedWord(it.key, it.value) }
                .sortedWith(IndexBuilder.BEST_PRIOR_FIRST).take(cap).map { it.word }
            // Filled only for the words that survived: across many dictionaries the rest would be
            // most of the memory.
            val rowOf = HashMap<String, Int>(words.size * 2)
            words.forEachIndexed { row, word -> rowOf[word] = row }
            val frequencies = ByteArray(words.size * sources.size)
            sources.forEachIndexed { i, source ->
                for ((word, frequency) in source.words) {
                    val row = rowOf[word] ?: continue
                    frequencies[row * sources.size + i] = clamp(frequency).toByte()
                }
            }
            val offensive = BitSet(words.size)
            words.forEachIndexed { row, word ->
                offensive[row] = sources.indices.all { i ->
                    frequencies[row * sources.size + i].toInt() == 0 || word in sources[i].offensive
                }
            }
            return SourcedIndex(sources.map { it.language }, counts, words, frequencies, offensive)
        }

        /** 0 means "not in this dictionary", so a held word is never below 1. */
        private fun clamp(frequency: Int) = frequency.coerceIn(1, FREQUENCIES - 1)

        /**
         * The index in [file] if it was built from [fingerprint], or null.
         *
         * Null is a normal answer -- missing, truncated, corrupt, stale, or from an older version --
         * and leads to a rebuild. Catches `Throwable` because `OutOfMemoryError` is among the
         * failures, and none of them may reach the keyboard.
         */
        fun read(file: File, fingerprint: String): SourcedIndex? = try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != MAGIC) return null
                if (input.readInt() != VERSION) return null
                if (input.readUTF() != fingerprint) return null
                val sources = input.readUnsignedByte()
                val languages = ArrayList<String>(sources)
                val counts = ArrayList<IntArray>(sources)
                repeat(sources) {
                    languages.add(input.readUTF())
                    counts.add(IntArray(FREQUENCIES) { input.readInt() })
                }
                val size = input.readInt()
                if (size < 0 || size > WordIndex.MAX_WORDS) return null
                val words = ArrayList<String>(size)
                val frequencies = ByteArray(size * sources)
                val offensive = BitSet(size)
                for (row in 0 until size) {
                    words.add(input.readUTF())
                    offensive[row] = input.readBoolean()
                    repeat(input.readUnsignedByte()) {
                        val source = input.readUnsignedByte()
                        if (source >= sources) return null
                        frequencies[row * sources + source] = input.readByte()
                    }
                }
                SourcedIndex(languages, counts, words, frequencies, offensive)
            }
        } catch (t: Throwable) {
            null
        }
    }
}
