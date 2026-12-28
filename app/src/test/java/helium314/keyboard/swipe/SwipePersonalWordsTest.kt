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
        override fun wordsFrom(file: File): SourceWords {
            walks++
            walked += file.name
            if (file.name == failOn) throw IllegalStateException("torn read")
            return SourceWords("cs", (1..wordsEach).map { "${file.nameWithoutExtension}$it" to maxOf(1, 200 - it) })
        }
    }

    private fun personal(name: String, bytes: String = "x"): File =
        File.createTempFile(name, ".dict").apply { deleteOnExit(); writeText(bytes) }

    @Test fun aWordFromThePersonalSourceIsFound() {
        val source = FakePersonal(listOf(personal("UserHistoryDictionary.cs")))

        val words = PersonalWords.words(source)

        assertTrue(words.any { it.startsWith("UserHistoryDictionary") }, "got $words")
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
     * Personal words are additive: they never evict a dictionary word and are never cut
     * themselves, or the word this feature exists for would be the one dropped.
     */
    @Test fun personalWordsAreAdditiveAndEvictNothing() {
        val base = WordIndex((1..50).map { IndexedWord("base$it", 1f - it / 100f) }, learnedPrior = 0.01f)

        val layered = PersonalWords.layered(base, listOf("mum", "Vrchlabi"))

        assertEquals(52, layered.words.size)
        assertTrue(base.words.all { it in layered.words }, "a base word was evicted or changed")
    }

    /**
     * A learned dictionary holds a few hundred words, so ranking it on its own scale put its top
     * word level with the most common word in Czech.
     */
    @Test fun aWordOnlyTheUserHasGetsTheFixedPriorAndNotFirstPlace() {
        val base = WordIndex(listOf(IndexedWord("je", 1f), IndexedWord("rare", 0.1f)), learnedPrior = 0.6f)

        val layered = PersonalWords.layered(base, listOf("Vrchlabi", "mum"))

        assertEquals(listOf(0.6f, 0.6f), layered.words.filter { it.word in setOf("Vrchlabi", "mum") }.map { it.prior })
        assertEquals("je", layered.words.first().word)
        assertEquals("rare", layered.words.last().word)
    }

    @Test fun aWordTheDictionaryKnowsKeepsTheDictionarysPriorAndLanguage() {
        val base = WordIndex(listOf(IndexedWord("ahoj", 0.4f, languages = 1)), listOf("cs"), learnedPrior = 0.9f)

        val layered = PersonalWords.layered(base, listOf("ahoj", "mum", "mum"))

        assertEquals(IndexedWord("ahoj", 0.4f, languages = 1), layered.words.single { it.word == "ahoj" })
        assertEquals(1, layered.words.count { it.word == "mum" }, "two personal files, one word")
        assertEquals(listOf("cs"), layered.languagesOf(layered.words.single { it.word == "ahoj" }))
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

    /** What the keyboard really writes: a directory that keeps its name while its files change. */
    @Test fun thePersonalFingerprintMovesWhenAFileInsideTheDictionaryIsWritten() {
        val dir = filesDir("UserHistoryDictionary.cs.dict")
        val dictionary = File(dir, "UserHistoryDictionary.cs.dict")
        val source = source(dir)
        val before = PersonalWords.fingerprint(source)

        File(dictionary, "UserHistoryDictionary.cs.dict.body").writeText("one word more than before")
        dictionary.setLastModified(1_000_000)
        val after = PersonalWords.fingerprint(source)
        dictionary.setLastModified(2_000_000)

        assertTrue(before != after, "a learned word would never be noticed")
        assertEquals(after, PersonalWords.fingerprint(source), "the directory's own time is not its content")
    }
    // ------- which files are personal, and which the user said to leave alone -------

    /**
     * As `ExpandableBinaryDictionary` leaves them: each dictionary is a **directory** holding a
     * header and a body, written by `ver4_dict_buffers.cpp`. These were plain files here once, and
     * the tests passed over a filter that threw away every real one.
     */
    private fun filesDir(vararg names: String): File {
        val dir = kotlin.io.path.createTempDirectory("filesDir").toFile()
        dir.deleteOnExit()
        File(dir, "dicts").mkdir()
        for (n in names) {
            val dictionary = File(dir, n).apply { mkdir() }
            File(dictionary, "$n.header").writeText("header")
            File(dictionary, "$n.body").writeText("body")
        }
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
        File(dir, "apps.cs.dict").writeText("a file, which the keyboard never writes here")

        val names = source(dir).files().map { it.name }

        assertEquals(listOf("UserHistoryDictionary.cs.dict"), names)
    }

}
