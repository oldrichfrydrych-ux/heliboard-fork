// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** A word the decoder can offer, with how likely it is before any gesture is considered.
 *  [prior] is `0f..1f`, computed within its source dictionary. [languages] is a bit per language,
 *  read through [WordIndex.languagesOf]. */
data class IndexedWord(val word: String, val prior: Float, val languages: Int = 0)

/**
 * The decoder's vocabulary.
 *
 * Persisted rather than rebuilt per session: a dictionary walks in trie order, so finding the most
 * probable N means enumerating all of it, and an IME process is killed often. What is stored is
 * geometry-free — words and priors — so rotation, one-handed mode, split and keyboard height do
 * not invalidate it. A **fingerprint** of the dictionaries it was built from does, which is the
 * only kind of staleness that matters: without it an index outlives the dictionary it came from
 * and offers words the user has removed.
 */
class WordIndex(val words: List<IndexedWord>, private val languages: List<String> = emptyList()) {
    /** The languages of the dictionaries holding [word]; empty where that is not known. */
    fun languagesOf(word: IndexedWord): List<String> =
        languages.filterIndexed { i, _ -> i < Int.SIZE_BITS && word.languages and (1 shl i) != 0 }

    /**
     * Writes the index, tagged with [fingerprint].
     *
     * Through a temporary file and a rename, because an IME is killed often — by the same argument
     * that makes the index worth persisting — and a kill halfway through a direct write leaves a
     * file that can only ever be rejected.
     */
    fun write(file: File, fingerprint: String) {
        val temp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(temp.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeUTF(fingerprint)
            out.writeInt(words.size)
            for (word in words) {
                out.writeUTF(word.word)
                out.writeFloat(word.prior)
            }
        }
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
    }

    companion object {
        private const val MAGIC = 0x53574950 // "SWIP"
        private const val VERSION = 1

        /** A ceiling on the declared word count. Anything past it is a corrupt header, not a
         *  vocabulary — and allocating for it throws `OutOfMemoryError`, which is an `Error` and
         *  would not be caught below. */
        const val MAX_WORDS = 4 * IndexBuilder.DEFAULT_CAP

        val EMPTY = WordIndex(emptyList())

        /**
         * The index in [file] if it was built from [fingerprint], or null.
         *
         * Null is a normal answer — missing, truncated, corrupt, stale, or written by an older
         * version — because the decoder's response to no index is to offer nothing and let the
         * caller fall back. Catches `Throwable`: the failure modes here include `OutOfMemoryError`
         * and the point of the function is that none of them reach the caller.
         */
        fun read(file: File, fingerprint: String): WordIndex? = try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != MAGIC) return null
                if (input.readInt() != VERSION) return null
                if (input.readUTF() != fingerprint) return null
                val size = input.readInt()
                if (size < 0 || size > MAX_WORDS) return null
                val words = ArrayList<IndexedWord>(size)
                repeat(size) { words.add(IndexedWord(input.readUTF(), input.readFloat())) }
                WordIndex(words)
            }
        } catch (t: Throwable) {
            null
        }
    }
}
