// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** A word the decoder can offer, with how likely it is before any gesture is considered.
 *  [prior] is `0f..1f`, rank-normalised within its source dictionary. */
data class IndexedWord(val word: String, val prior: Float)

/**
 * The decoder's vocabulary.
 *
 * Persisted rather than rebuilt per session: a dictionary walks in trie order, so finding the most
 * probable N means enumerating all of it, and an IME process is killed often. What is stored is
 * geometry-free — words and priors — so rotation, one-handed mode, split and keyboard height do
 * not invalidate it. Only a change of dictionaries does.
 */
class WordIndex(val words: List<IndexedWord>) {

    fun write(file: File) {
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeInt(words.size)
            for (word in words) {
                out.writeUTF(word.word)
                out.writeFloat(word.prior)
            }
        }
    }

    companion object {
        private const val MAGIC = 0x53574950 // "SWIP"
        private const val VERSION = 1

        val EMPTY = WordIndex(emptyList())

        /**
         * The index in [file], or null if there is none to read — missing, truncated, corrupt, or
         * written by an older version. Null is a normal answer: the decoder then offers nothing
         * and the caller falls back.
         */
        fun read(file: File): WordIndex? = try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != MAGIC) return null
                if (input.readInt() != VERSION) return null
                val size = input.readInt()
                if (size < 0) return null
                val words = ArrayList<IndexedWord>(size)
                repeat(size) { words.add(IndexedWord(input.readUTF(), input.readFloat())) }
                WordIndex(words)
            }
        } catch (e: Exception) {
            null
        }
    }
}
