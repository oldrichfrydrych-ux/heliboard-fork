// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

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
    @Test fun anIndexRoundTripsThroughAFile() {
        val index = WordIndex(listOf(IndexedWord("hello", 0.9f), IndexedWord("česky", 0.5f)))
        val file = File.createTempFile("index", ".bin")
        index.write(file)
        assertEquals(index.words, WordIndex.read(file)?.words)
    }

    /** Review Focus: no index yet is a normal state, not an error. */
    @Test fun readingAMissingOrCorruptFileGivesNull() {
        assertNull(WordIndex.read(File("nope.bin")))
        val junk = File.createTempFile("junk", ".bin").apply { writeText("not an index") }
        assertNull(WordIndex.read(junk))
    }

    @Test fun theEmptyIndexHasNoWords() {
        assertTrue(WordIndex.EMPTY.words.isEmpty())
    }
}
