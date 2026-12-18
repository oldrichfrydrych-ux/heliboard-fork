// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The personal overlay: the words the index could not see.
 *
 * Learned words, the Android personal dictionary, contacts and app names all live in the root of
 * `filesDir`, while the index walks `filesDir/dicts/<locale>` -- so nothing ever looked in the
 * directory they are in. This layers them on top.
 *
 * The walk itself needs the native library, so these drive a fake source, as
 * [SwipeIndexServiceTest] does for the same reason.
 */
class SwipePersonalWordsTest {

    private class FakePersonal(var files: List<File>, var wordsEach: Int = 1) : DictionarySource {
        var walks = 0
        val walked = mutableListOf<String>()
        var failOn: String? = null
        override fun files(): List<File> = files
        override fun wordsFrom(file: File): List<IndexedWord> {
            walks++
            walked += file.name
            if (file.name == failOn) throw IllegalStateException("torn read")
            return (1..wordsEach).map { IndexedWord("${file.nameWithoutExtension}$it", 0.5f / it) }
        }
    }

    private fun personal(name: String, bytes: String = "x"): File =
        File.createTempFile(name, ".dict").apply { deleteOnExit(); writeText(bytes) }

    @Test fun aWordFromThePersonalSourceIsFound() {
        val source = FakePersonal(listOf(personal("UserHistoryDictionary.cs")))

        val words = PersonalWords.words(source)

        assertTrue(words.any { it.word.startsWith("UserHistoryDictionary") }, "got $words")
    }

    /**
     * One file the app is writing to while we read it must not cost the other three.
     *
     * This is the risk the design accepted by opening the files directly rather than adding upstream
     * surface: `ExpandableBinaryDictionary` flushes asynchronously and can replace a file under us.
     * The answer is that a torn read is survivable, and this is where that is true or not.
     */
    @Test fun oneUnreadableFileIsSkippedAndTheRestStillArrive() {
        val bad = personal("contacts.cs")
        val source = FakePersonal(listOf(personal("UserHistoryDictionary.cs"), bad, personal("apps.cs")))
        source.failOn = bad.name

        val words = PersonalWords.words(source)

        assertEquals(2, words.size, "a torn read took the other files with it: $words")
    }

    /**
     * The whole point of the overlay, and the thing that would have gone quietly wrong.
     *
     * `IndexBuilder.merge` sorts by prior and takes `DEFAULT_CAP`. A base already at the cap would
     * therefore evict its lowest-prior words to fit the overlay -- and if a learned word's prior
     * lands low, the word this feature exists for is the one dropped. Personal words are additive:
     * they never evict a dictionary word and can never be evicted by one.
     */
    @Test fun personalWordsAreAdditiveAndEvictNothing() {
        val base = WordIndex((1..50).map { IndexedWord("base$it", 1f - it / 100f) })
        val overlay = listOf(IndexedWord("mum", 0.001f), IndexedWord("Vrchlabi", 0.002f))

        val layered = PersonalWords.layered(base, overlay)

        assertEquals(52, layered.words.size)
        assertTrue(layered.words.any { it.word == "mum" }, "the lowest-prior personal word was cut")
        assertTrue(base.words.all { b -> layered.words.any { it.word == b.word } }, "a base word was evicted")
    }

    @Test fun aWordInBothAppearsOnceAtTheHigherPrior() {
        val base = WordIndex(listOf(IndexedWord("ahoj", 0.4f)))

        val layered = PersonalWords.layered(base, listOf(IndexedWord("ahoj", 0.9f)))

        assertEquals(1, layered.words.size, "the word was duplicated")
        assertEquals(0.9f, layered.words.single().prior)
    }

    @Test fun anEmptyOverlayLeavesTheIndexExactlyAsItWas() {
        val base = WordIndex(listOf(IndexedWord("ahoj", 0.4f), IndexedWord("ne", 0.3f)))

        assertEquals(base.words, PersonalWords.layered(base, emptyList()).words)
    }

    // ------- the fingerprint, which must be the overlay's own -------

    @Test fun thePersonalFingerprintMovesWhenALearnedWordIsWritten() {
        val file = personal("UserHistoryDictionary.cs", "one")
        val source = FakePersonal(listOf(file))
        val before = PersonalWords.fingerprint(source)

        file.writeText("the file after learning a word, which is longer")

        assertTrue(before != PersonalWords.fingerprint(source), "the overlay would never refresh")
    }
    // ------- which files are personal, and which the user said to leave alone -------

    private fun filesDir(vararg names: String): File {
        val dir = kotlin.io.path.createTempDirectory("filesDir").toFile()
        dir.deleteOnExit()
        File(dir, "dicts").mkdir()
        for (n in names) File(dir, n).writeText("x")
        return dir
    }

    private fun source(
        dir: File,
        personalized: Boolean = true,
        contacts: Boolean = true,
        apps: Boolean = true,
    ) = PersonalDictionaries(dir, { personalized }, { contacts }, { apps })

    @Test fun allFourAreFoundWhenEverySettingIsOn() {
        val dir = filesDir(
            "UserHistoryDictionary.cs.dict", "userunigram.cs.dict",
            "contacts.cs.dict", "apps.cs.dict",
        )

        assertEquals(4, source(dir).files().size)
    }

    /**
     * A user who turned contacts off said they do not want them in the keyboard. Putting them in
     * the swipe vocabulary would be the same leak by another route.
     */
    @Test fun contactsAreNotReadWhenTheSettingIsOff() {
        val dir = filesDir("contacts.cs.dict", "apps.cs.dict")

        val names = source(dir, contacts = false).files().map { it.name }

        assertEquals(listOf("apps.cs.dict"), names)
    }

    @Test fun learnedWordsAndThePersonalDictionaryBothFollowThePersonalizedSetting() {
        val dir = filesDir("UserHistoryDictionary.cs.dict", "userunigram.cs.dict", "apps.cs.dict")

        val names = source(dir, personalized = false).files().map { it.name }

        assertEquals(listOf("apps.cs.dict"), names)
    }

    @Test fun withEverySettingOffNothingIsEvenListed() {
        val dir = filesDir("UserHistoryDictionary.cs.dict", "contacts.cs.dict")

        assertTrue(source(dir, personalized = false, contacts = false, apps = false).files().isEmpty())
    }

    /**
     * The base index owns `dicts/`, and a file the user dropped into `filesDir` is not a dictionary
     * the keyboard wrote. Both are why this lists by name instead of walking.
     */
    @Test fun theBaseIndexDirectoryAndStrayFilesAreLeftAlone() {
        val dir = filesDir("UserHistoryDictionary.cs.dict", "something-else.dict", "contacts.cs.txt")

        val names = source(dir).files().map { it.name }

        assertEquals(listOf("UserHistoryDictionary.cs.dict"), names)
    }

}
