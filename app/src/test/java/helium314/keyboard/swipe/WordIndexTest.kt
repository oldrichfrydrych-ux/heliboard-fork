// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import java.io.DataOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The index as it lives on disk.
 *
 * It is persisted because building it is expensive — the dictionary walks in trie order, so the
 * "most probable N" cap bounds memory and not build time — and an IME process is killed often. A
 * stale or corrupt file has to read as "no index" rather than as garbage, because the decoder's
 * answer to no index is to say nothing and let the caller fall back.
 */
class WordIndexTest {
    private val fingerprint = "cs:abc123,en:def456"

    private fun temp() = File.createTempFile("index", ".bin").apply { deleteOnExit() }

    @Test fun anIndexRoundTripsThroughAFile() {
        val index = WordIndex(listOf(IndexedWord("hello", 0.9f), IndexedWord("česky", 0.5f)))
        val file = temp()
        index.write(file, fingerprint)
        assertEquals(index.words, WordIndex.read(file, fingerprint)?.words)
    }

    /** Review Focus: no index yet is a normal state, not an error. */
    @Test fun readingAMissingOrCorruptFileGivesNull() {
        assertNull(WordIndex.read(File("nope.bin"), fingerprint))
        val junk = temp().apply { writeText("not an index") }
        assertNull(WordIndex.read(junk, fingerprint))
    }

    /**
     * Review, critical: a bogus *positive* size was accepted and handed to `ArrayList(size)`,
     * which throws `OutOfMemoryError` — an `Error`, so the `catch (Exception)` did not catch it and
     * a single flipped byte took the keyboard process down. Totality is this function's whole
     * contract, because null is the normal "no index yet" answer.
     */
    @Test fun aCorruptSizeFieldReadsAsNoIndexRatherThanCrashing() {
        val file = temp()
        DataOutputStream(file.outputStream()).use {
            it.writeInt(0x53574950) // magic
            it.writeInt(1)          // version
            it.writeUTF(fingerprint)
            it.writeInt(Int.MAX_VALUE)
        }
        assertNull(WordIndex.read(file, fingerprint))
    }

    @Test fun anIndexTruncatedMidListReadsAsNoIndex() {
        val file = temp()
        WordIndex((1..50).map { IndexedWord("word$it", 0.5f) }).write(file, fingerprint)
        val whole = file.readBytes()
        file.writeBytes(whole.copyOf(whole.size / 2))
        assertNull(WordIndex.read(file, fingerprint))
    }

    /**
     * Review: the header recorded nothing about where the words came from, so an index outlived
     * the dictionaries it was built from — remove the Czech dictionary and the old index still
     * loaded, offering words from a dictionary that is gone.
     */
    @Test fun anIndexBuiltFromOtherDictionariesReadsAsNoIndex() {
        val file = temp()
        WordIndex(listOf(IndexedWord("hello", 0.9f))).write(file, fingerprint)
        assertNull(WordIndex.read(file, "cs:999999"))
        assertEquals(1, WordIndex.read(file, fingerprint)?.words?.size)
    }

    @Test fun theEmptyIndexHasNoWords() {
        assertTrue(WordIndex.EMPTY.words.isEmpty())
    }
}
