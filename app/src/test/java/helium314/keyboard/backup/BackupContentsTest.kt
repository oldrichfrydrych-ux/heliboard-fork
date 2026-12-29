// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * That the automatic backup takes configuration and leaves behind everything that records what was
 * typed or pasted.
 *
 * The entry names here are the real ones a backup contains, taken from `BackupZipEntryNameTest`.
 */
class BackupContentsTest {

    private fun matches(patterns: List<Regex>, name: String) = patterns.any { name.matches(it) }

    @Test fun theConfigurationBackupLeavesOutWhatWasTypedAndPasted() {
        val left = listOf(
            "UserHistoryDictionary.en/UserHistoryDictionary.en.body",
            "UserHistoryDictionary.en/UserHistoryDictionary.en.header",
            "clipboard/db",
        )
        for (name in left) {
            assertTrue(matches(BackupContents.everything, name), "the manual backup should still take $name")
            assertFalse(
                matches(BackupContents.configurationOnly, name),
                "the automatic backup must not take $name",
            )
        }
    }

    @Test fun theConfigurationBackupStillTakesTheSettingsAndTheLooks() {
        val kept = listOf(
            "blacklists/en.txt",
            "layouts/custom.foo.json",
            // An imported dictionary, not a personal one: "user" says who added the file. Czech is
            // not in the APK, so a backup without it restores a keyboard that cannot suggest Czech.
            "dicts/cs/main_user.dict",
            "dicts/cs/ngram_user.dict",
            "custom_background_image",
            "custom_font",
            "custom_emoji_font",
        )
        for (name in kept) {
            assertTrue(matches(BackupContents.configurationOnly, name), "the automatic backup should take $name")
        }
    }

    /**
     * The narrow list is the wide one minus two, not a list of its own.
     *
     * So a pattern added to the manual backup appears in the automatic one as well, where somebody
     * has to decide about it, rather than being quietly left out for ever.
     */
    @Test fun theNarrowListIsDerivedFromTheWideOne() {
        assertEquals(
            BackupContents.everything.size - 2,
            BackupContents.configurationOnly.size,
            "the two lists have drifted apart; the narrow one is meant to be the wide one minus two",
        )
        assertTrue(BackupContents.configurationOnly.all { narrow ->
            BackupContents.everything.any { it.pattern == narrow.pattern }
        })
    }

    @Test fun theLearnedWordsBackupTakesOnlyWhatWasTyped() {
        val taken = listOf(
            "UserHistoryDictionary.en/UserHistoryDictionary.en.body",
            "UserHistoryDictionary.en/UserHistoryDictionary.en.header",
        )
        for (name in taken) assertTrue(matches(BackupContents.learnedWords, name), "not taken: $name")

        val left = listOf(
            "clipboard/db",                 // what was pasted stays on the phone
            "dicts/cs/main_user.dict",      // imported, not learned
            "custom_font",
            "blacklists/en.txt",
        )
        for (name in left) assertFalse(matches(BackupContents.learnedWords, name), "taken: $name")
    }

    @Test fun learnedWordsAndConfigurationTogetherAreEverythingButTheClipboard() {
        val both = (BackupContents.learnedWords + BackupContents.configurationOnly).map { it.pattern }.toSet()
        val everythingButTheClipboard =
            BackupContents.everything.map { it.pattern }.toSet() - "clipboard/.*"
        assertEquals(everythingButTheClipboard, both)
    }

    @Test fun theTwoListsDoNotOverlap() {
        val configuration = BackupContents.configurationOnly.map { it.pattern }.toSet()
        for (pattern in BackupContents.learnedWords.map { it.pattern }) {
            assertFalse(pattern in configuration, "in both backups: $pattern")
        }
    }
}
