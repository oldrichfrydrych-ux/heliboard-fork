// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * That the personal dictionary survives the trip through the backup file, and that restoring it
 * twice does not leave the phone with every word in it twice.
 *
 * Only the halves that need no content provider are here. Reading and writing
 * `UserDictionary.Words` is checked on a device -- see
 * `docs/superpowers/plans/2026-12-29-encrypted-learned-words-backup.md`, task 6.
 */
class PersonalDictionaryEntriesTest {

    private val words = listOf(
        PersonalWord("Frýdrych", frequency = 250, locale = "cs_CZ"),
        PersonalWord("kbely", shortcut = "kb", frequency = 100, locale = "cs_CZ"),
        PersonalWord("HeliBoard", frequency = 250, locale = null),
    )

    @Test fun wordsRoundTripThroughJson() {
        assertEquals(words, PersonalDictionaryEntries.fromJson(PersonalDictionaryEntries.toJson(words)))
    }

    @Test fun aMissingShortcutStaysNull() {
        val back = PersonalDictionaryEntries.fromJson(PersonalDictionaryEntries.toJson(words))
        assertNull(back.first { it.word == "Frýdrych" }.shortcut)
        assertEquals("kb", back.first { it.word == "kbely" }.shortcut)
    }

    @Test fun anEmptyListRoundTrips() {
        assertEquals(emptyList(), PersonalDictionaryEntries.fromJson(PersonalDictionaryEntries.toJson(emptyList())))
    }

    @Test fun unknownFieldsInTheJsonAreIgnored() {
        // A backup written by a later version, opened by this one.
        val json = """[{"word":"ahoj","frequency":250,"somethingNew":true}]"""
        assertEquals(listOf(PersonalWord("ahoj")), PersonalDictionaryEntries.fromJson(json))
    }

    @Test fun jsonThatIsNotAWordListIsRefused() {
        assertTrue(runCatching { PersonalDictionaryEntries.fromJson("not json at all") }.isFailure)
    }

    @Test fun aWordAlreadyThereIsNotOfferedAgain() {
        assertEquals(emptyList(), PersonalDictionaryEntries.missing(existing = words, incoming = words))
    }

    @Test fun theSameWordInAnotherLocaleIsOffered() {
        val english = PersonalWord("kbely", shortcut = "kb", frequency = 100, locale = "en_US")
        assertEquals(listOf(english), PersonalDictionaryEntries.missing(existing = words, incoming = words + english))
    }

    @Test fun aWordWhoseShortcutIsNewIsOffered() {
        val renamed = PersonalWord("kbely", shortcut = "kbe", frequency = 100, locale = "cs_CZ")
        assertEquals(listOf(renamed), PersonalDictionaryEntries.missing(existing = words, incoming = listOf(renamed)))
    }

    @Test fun aDifferentFrequencyIsNotANewWord() {
        // The frequency is the keyboard's own weighting, not something the user typed. A restore
        // that re-added the word only because its weight has moved would duplicate it.
        val heavier = words.map { it.copy(frequency = it.frequency + 1) }
        assertEquals(emptyList(), PersonalDictionaryEntries.missing(existing = words, incoming = heavier))
    }

    @Test fun theEntryNameIsTheOneTheRestoreLooksFor() {
        assertEquals("personal_dictionary.json", PersonalDictionaryEntries.ENTRY_NAME)
    }
}
