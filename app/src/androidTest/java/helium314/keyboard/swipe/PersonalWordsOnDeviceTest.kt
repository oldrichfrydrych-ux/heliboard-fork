// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import androidx.test.platform.app.InstrumentationRegistry
import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.dictionary.ExpandableBinaryDictionary
import helium314.keyboard.latin.dictionary.history.UserHistoryDictionary
import helium314.keyboard.latin.makedict.DictionaryHeader
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A learned word, from the keyboard's own dictionary writer to the swipe vocabulary.
 *
 * The unit tests have to imitate what is on disk, and for a while they imitated it wrongly: plain
 * files, where the native code writes directories. Nothing real was ever read and every test passed.
 * This one lets [ExpandableBinaryDictionary] write, and reads what it wrote.
 *
 * In a directory of its own under the cache, so the user's learned words are neither read nor touched.
 */
class PersonalWordsOnDeviceTest {

    @Test fun aWordTheKeyboardLearnedReachesTheSwipeVocabulary() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "personal-words-test").apply { deleteRecursively(); mkdirs() }
        try {
            val name = "UserHistoryDictionary.cs"
            val source = PersonalDictionaries(dir, { true }, { false }, { false })
            val history = object : ExpandableBinaryDictionary(
                context, name, Locale("cs"), Dictionary.TYPE_USER_HISTORY, File(dir, "$name.dict")
            ) {
                override fun loadInitialContentsLocked() {}
                override fun getHeaderAttributeMap() = super.getHeaderAttributeMap().apply {
                    put(DictionaryHeader.USES_FORGETTING_CURVE_KEY, DictionaryHeader.ATTRIBUTE_VALUE_TRUE)
                    put(DictionaryHeader.HAS_HISTORICAL_INFO_KEY, DictionaryHeader.ATTRIBUTE_VALUE_TRUE)
                }
            }
            history.reloadDictionaryIfRequired()
            learn(history, "Vrchlabí")
            assertTrue(File(dir, "$name.dict").isDirectory, "not what the keyboard writes: ${dir.list()?.toList()}")
            assertEquals(listOf("Vrchlabí"), PersonalWords.words(source))

            // And one learned later is noticed, which is what the refresh when the keyboard hides needs.
            val before = PersonalWords.fingerprint(source)
            learn(history, "Křižíkova")
            assertTrue(before != PersonalWords.fingerprint(source), "the change would go unnoticed")
            assertEquals(setOf("Vrchlabí", "Křižíkova"), PersonalWords.words(source).toSet())
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Types [word] and closes the field, then waits for the background write to land. */
    private fun learn(history: ExpandableBinaryDictionary, word: String) {
        val now = (System.currentTimeMillis() / 1000).toInt()
        repeat(3) {
            UserHistoryDictionary.addToDictionary(history, NgramContext.EMPTY_PREV_WORDS_INFO, word, true, now)
        }
        history.onFinishInput()
        Thread.sleep(WRITE_MILLIS)
    }

    private companion object {
        const val WRITE_MILLIS = 1_500L
    }
}
