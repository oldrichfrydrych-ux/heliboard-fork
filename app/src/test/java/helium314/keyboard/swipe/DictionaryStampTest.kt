// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * What identifies a dictionary's *contents*, as opposed to the copy of it that happens to be on
 * disk right now.
 *
 * The distinction is the whole point. Extracting a dictionary from the APK writes the same bytes
 * to a new file with a new modification time, so anything derived from `lastModified()` says
 * "a different dictionary" after every install -- and the swipe index, which takes minutes to
 * build, is thrown away and rebuilt for nothing. The header is the part of the file that travels
 * with the contents: format version, locale, dictionary id, version and date.
 */
class DictionaryStampTest {

    private fun dict(bytes: ByteArray): File =
        File.createTempFile("main_cs", ".dict").apply { deleteOnExit(); writeBytes(bytes) }

    @Test fun aDictionaryHeaderHasAStamp() {
        assertNotNull(DictionaryStamp.of(dict(dictionaryBytes())))
    }

    /** The reason this exists: the same dictionary, extracted again, is the same dictionary. */
    @Test fun theSameDictionaryWrittenAgainLaterHasTheSameStamp() {
        val bytes = dictionaryBytes()
        val first = dict(bytes)
        val second = dict(bytes)
        second.setLastModified(first.lastModified() + 500_000)
        assertEquals(DictionaryStamp.of(first), DictionaryStamp.of(second))
    }

    @Test fun aDifferentDictionaryVersionHasADifferentStamp() {
        val a = dict(dictionaryBytes(attributes = "version=54"))
        val b = dict(dictionaryBytes(attributes = "version=55"))
        assertNotEquals(DictionaryStamp.of(a), DictionaryStamp.of(b))
    }

    @Test fun aDifferentFormatVersionHasADifferentStamp() {
        val a = dict(dictionaryBytes(version = 202))
        val b = dict(dictionaryBytes(version = 203))
        assertNotEquals(DictionaryStamp.of(a), DictionaryStamp.of(b))
    }

    /** The body is megabytes, and reading it would defeat the point of a stamp cheap enough to
     *  compute on every start. */
    @Test fun theStampDoesNotDependOnTheDictionaryBody() {
        val a = dict(dictionaryBytes(body = 7))
        val b = dict(dictionaryBytes(body = 9))
        assertEquals(DictionaryStamp.of(a), DictionaryStamp.of(b))
    }

    // ------- files that are not dictionaries -------
    //
    // None of these may throw. The stamp is computed over whatever happens to be in the cache
    // directories, and one unreadable file there must not stop the keyboard fingerprinting the
    // rest -- the fingerprint falls back to the file's name and length, which is what it had
    // before this class existed.

    @Test fun aFileWithoutTheMagicNumberHasNoStamp() {
        assertNull(DictionaryStamp.of(dict("this is not a dictionary at all".toByteArray())))
    }

    @Test fun aFileTooShortToHoldAHeaderHasNoStamp() {
        assertNull(DictionaryStamp.of(dict(dictionaryBytes().copyOf(6))))
    }

    /** A truncated copy: the header says more than the file holds. */
    @Test fun aHeaderLongerThanTheFileHasNoStamp() {
        assertNull(DictionaryStamp.of(dict(dictionaryBytes().copyOf(14))))
    }

    @Test fun anEmptyFileHasNoStamp() {
        assertNull(DictionaryStamp.of(dict(ByteArray(0))))
    }

    @Test fun aMissingFileHasNoStamp() {
        assertNull(DictionaryStamp.of(dict(dictionaryBytes()).apply { delete() }))
    }
}
