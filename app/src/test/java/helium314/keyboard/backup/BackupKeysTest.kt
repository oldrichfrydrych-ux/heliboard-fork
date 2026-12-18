// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import helium314.keyboard.latin.settings.Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * That the automatic backup carries configuration and nothing else, and that the same question
 * decides what may ask for a backup.
 *
 * The interesting test is the last one. This fork keeps its own list because upstream's is private
 * and answers a different question, and two lists that have to agree are a standing invitation to
 * drift — so one test reaches upstream's by reflection and holds them together.
 */
class BackupKeysTest {

    @Test fun aRecordOfWhichEmojiWereUsedIsNotConfiguration() {
        assertFalse(BackupKeys.isConfiguration(Settings.PREF_RECENT_EMOJIS))
    }

    @Test fun theChosenThemeAndASnippetAreConfiguration() {
        assertTrue(BackupKeys.isConfiguration("theme_colors"))
        assertTrue(BackupKeys.isConfiguration("theme_bundle_my-theme"))
        assertTrue(BackupKeys.isConfiguration("text_expander_snippets_json"))
    }

    /** One key per app and per window position, so they are matched by prefix or not at all. */
    @Test fun perAppAndPerWindowNotesAreNotConfiguration() {
        assertFalse(BackupKeys.isConfiguration(Settings.PREF_SAVED_APP_SUBTYPE_PREFIX + "com.example.app"))
        assertFalse(BackupKeys.isConfiguration("floating_pos_x"))
    }

    @Test fun filteringKeepsTheConfigurationAndDropsTheRest() {
        val all = mapOf(
            "theme_colors" to "dark",
            "text_expander_snippets_json" to "[]",
            Settings.PREF_RECENT_EMOJIS to "😀",
            "floating_pos_y" to 12,
        )
        assertEquals(setOf("theme_colors", "text_expander_snippets_json"), BackupKeys.configurationOnly(all).keys)
    }

    /**
     * Upstream's own list of preferences that are not worth a reload is, key for key, the set this
     * treats as not configuration — because both are asking "is this a note of what was done".
     *
     * Reached by reflection on purpose. `Settings.reloadOnChanged` is private and is left that way:
     * widening an upstream method for a fork feature is the edit this project avoids. The cost of
     * keeping a second list is that it can drift, so this is the test that notices. If upstream adds
     * a key to theirs, this fails rather than the backup quietly carrying a record of use.
     */
    @Test fun upstreamAgreesAboutEveryKeyItExcludesFromAReload() {
        val reloadOnChanged = Settings::class.java
            .getDeclaredMethod("reloadOnChanged", String::class.java)
            .apply { isAccessible = true }

        fun upstreamReloads(key: String) = reloadOnChanged.invoke(null, key) as Boolean

        val keys = listOf(
            Settings.PREF_RECENT_EMOJIS,
            Settings.PREF_LAST_SHOWN_EMOJI_CATEGORY_ID,
            Settings.PREF_LAST_SHOWN_EMOJI_CATEGORY_PAGE_ID,
            Settings.PREF_SELECTED_SUBTYPE,
            Settings.PREF_DONT_SHOW_MISSING_DICTIONARY_DIALOG,
            Settings.PREF_SAVED_APP_SUBTYPE_PREFIX + "com.example.app",
            "floating_pos_x",
            // and one that is configuration, so the test cannot pass by answering false to everything
            "theme_colors",
        )

        for (key in keys) {
            assertEquals(
                upstreamReloads(key),
                BackupKeys.isConfiguration(key),
                "the two lists disagree about \"$key\"",
            )
        }
    }
}
