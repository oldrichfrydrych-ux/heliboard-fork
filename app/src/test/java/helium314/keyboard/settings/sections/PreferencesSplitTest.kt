// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.haptics.DistinctHaptics
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.settings.SettingsContainer
import helium314.keyboard.settings.screens.clipboardItems
import helium314.keyboard.settings.screens.feedbackItems
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Upstream's "Preferences" screen held 27 settings under a name that, inside settings, means
 * "settings". Splitting it is the one place this redesign can silently lose a setting, so the
 * split is checked against the list it started from rather than by opening the screens.
 */
@RunWith(RobolectricTestRunner::class)
class PreferencesSplitTest {

    /**
     * Every key upstream's "Preferences" screen listed, at commit 10638635. Written down here
     * because the point of the test is that nothing fell out, and the old list is gone from the
     * code by the time the test runs.
     */
    private fun oldPreferencesItems(): Set<String> = setOf(
        // settings_category_input
        Settings.PREF_SHOW_HINTS,
        Settings.PREF_POPUP_KEYS_HINT_ORDER,
        Settings.PREF_POPUP_KEYS_ORDER,
        Settings.PREF_SHOW_POPUP_HINTS,
        Settings.PREF_SHOW_TLD_POPUP_KEYS,
        Settings.PREF_POPUP_ON,
        Settings.PREF_VIBRATE_ON,
        Settings.PREF_VIBRATION_DURATION_SETTINGS,
        Settings.PREF_VIBRATE_IN_DND_MODE,
        Settings.PREF_SOUND_ON,
        Settings.PREF_KEYPRESS_SOUND_VOLUME,
        Settings.PREF_SAVE_SUBTYPE_PER_APP,
        Settings.PREF_SHOW_EMOJI_DESCRIPTIONS,
        // settings_category_additional_keys
        Settings.PREF_SHOW_NUMBER_ROW,
        Settings.PREF_LOCALIZED_NUMBER_ROW,
        Settings.PREF_SHOW_NUMBER_ROW_HINTS,
        Settings.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS,
        Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY,
        Settings.PREF_LANGUAGE_SWITCH_KEY,
        Settings.PREF_SHOW_EMOJI_KEY,
        Settings.PREF_SHOW_DPAD_KEY,
        Settings.PREF_REMOVE_REDUNDANT_POPUPS,
        // settings_category_clipboard_history
        Settings.PREF_ENABLE_CLIPBOARD_HISTORY,
        Settings.PREF_CLIPBOARD_HISTORY_RETENTION_TIME,
        Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST,
        Settings.PREF_CLIPBOARD_USE_FILES,
        Settings.PREF_CLIPBOARD_FILES_SIZE_LIMIT,
    )

    /**
     * The keys the three screens show in one state of the preferences.
     *
     * [numberRow] is a parameter rather than a constant because the number row makes two settings
     * mutually exclusive: the hints row only exists while it is on, and
     * `PREF_SHOW_NUMBER_ROW_IN_SYMBOLS` only while it is off. "Every flag true" would therefore
     * report a setting as lost that is merely in the other state.
     */
    private fun splitKeys(numberRow: Boolean): List<String> =
        (feedbackItems(hasVibrator = true, vibrateOn = true, soundOn = true) +
            clipboardItems(historyEnabled = true, useFiles = true) +
            keysItems(showHints = true, numberRow = numberRow, localizedNumberRowAvailable = true))
            .filterIsInstance<String>()

    /** Everything the three screens can show, across both states of the number row. */
    private fun allReachableKeys(): Set<String> =
        splitKeys(numberRow = true).toSet() + splitKeys(numberRow = false).toSet()

    @Test
    fun `no setting is lost in the split`() {
        val after = allReachableKeys() + Settings.PREF_SAVE_SUBTYPE_PER_APP
        assertEquals(emptySet<String>(), oldPreferencesItems() - after)
    }

    @Test
    fun `the split invents no setting that was not there before`() {
        val after = allReachableKeys() + Settings.PREF_SAVE_SUBTYPE_PER_APP - DistinctHaptics.PREF_DISTINCT_HAPTICS // added later
        assertEquals(emptySet<String>(), after - oldPreferencesItems())
    }

    @Test
    fun `no setting lands on two screens`() {
        listOf(true, false).forEach { numberRow ->
            val all = splitKeys(numberRow)
            assertEquals(all.size, all.toSet().size)
        }
    }

    @Test
    fun `feedback holds only haptics and sound`() {
        assertEquals(
            setOf(
                Settings.PREF_VIBRATE_ON,
                Settings.PREF_VIBRATION_DURATION_SETTINGS,
                DistinctHaptics.PREF_DISTINCT_HAPTICS,
                Settings.PREF_VIBRATE_IN_DND_MODE,
                Settings.PREF_SOUND_ON,
                Settings.PREF_KEYPRESS_SOUND_VOLUME,
            ),
            feedbackItems(hasVibrator = true, vibrateOn = true, soundOn = true)
                .filterIsInstance<String>().toSet(),
        )
    }

    /** The split re-slices item lists; this is the mistake it could make. */
    @Test
    fun `SettingsContainer still constructs`() {
        SettingsContainer(ApplicationProvider.getApplicationContext<Context>())
    }
}
