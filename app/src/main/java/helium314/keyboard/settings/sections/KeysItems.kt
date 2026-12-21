// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Settings

/**
 * Which keys the keyboard shows, and what a long press on one does.
 *
 * The third slice of upstream's "Preferences": its whole `settings_category_additional_keys`
 * block, plus the popup and hint settings that sat under `settings_category_input` next to the
 * vibration switches. Both are about the keys, so both go in front of the toolbar settings on the
 * same screen -- the toolbar being the one row of keys that was already there.
 *
 * It lives here rather than in `ToolbarScreen.kt` so that the upstream file takes one hunk (a call
 * and an import) instead of forty lines, which is what keeps the merge tractable.
 *
 * A plain function of the flags it depends on, so the split can be tested without a screen.
 */
fun keysItems(
    showHints: Boolean,
    numberRow: Boolean,
    localizedNumberRowAvailable: Boolean,
): List<Any?> = listOf(
    R.string.settings_category_additional_keys,
    Settings.PREF_SHOW_NUMBER_ROW,
    if (localizedNumberRowAvailable) Settings.PREF_LOCALIZED_NUMBER_ROW else null,
    if (showHints && numberRow) Settings.PREF_SHOW_NUMBER_ROW_HINTS else null,
    if (!numberRow) Settings.PREF_SHOW_NUMBER_ROW_IN_SYMBOLS else null,
    Settings.PREF_SHOW_LANGUAGE_SWITCH_KEY,
    Settings.PREF_LANGUAGE_SWITCH_KEY,
    Settings.PREF_SHOW_EMOJI_KEY,
    Settings.PREF_SHOW_DPAD_KEY,
    Settings.PREF_REMOVE_REDUNDANT_POPUPS,
    R.string.settings_category_popups,
    Settings.PREF_SHOW_HINTS,
    if (showHints) Settings.PREF_POPUP_KEYS_HINT_ORDER else null,
    Settings.PREF_POPUP_KEYS_ORDER,
    Settings.PREF_SHOW_POPUP_HINTS,
    Settings.PREF_SHOW_TLD_POPUP_KEYS,
    Settings.PREF_POPUP_ON,
    Settings.PREF_SHOW_EMOJI_DESCRIPTIONS,
)

/**
 * The languages whose own digits can replace the number row.
 *
 * A copy of the list `PreferencesScreen.kt` keeps file-private. It is a copy on purpose and only
 * until that file goes: this task leaves the old screen working so that every commit in between
 * still builds, and Task 8 deletes it along with the old home screen, leaving this the only copy.
 */
val localesWithLocalizedNumberRow =
    listOf("ar", "bn", "ckb", "fa", "gu", "hi", "kn", "mr", "ne", "th", "ur")
