// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import helium314.keyboard.latin.settings.Settings

/**
 * Which preferences are configuration, and which are a record of what was done.
 *
 * One list doing two jobs, because they turn out to be the same list.
 *
 * **It decides what goes into an automatic backup.** Olda's ruling of 2026-12-18
 * (`specs/2026-12-18-automatic-backup-design.md`) is that the automatic backup carries configuration
 * and nothing that records what was typed or pasted — so `recent_emojis`, a list of the emoji someone
 * reached for, is exactly what it excludes, even though it lives among the settings rather than in a
 * dictionary.
 *
 * **It also decides what may trigger one**, and that is the half that would have been a bug.
 * `recent_emojis` is written every time an emoji is tapped, `selected_subtype` on every language
 * switch, `floating_pos…` on every drag of the floating window. A listener that rescheduled on any
 * key would reschedule continuously while the keyboard was in use, and because each reschedule
 * restarts the job's minimum latency, the backup would be pushed back for as long as someone kept
 * typing. It would write least when there was most to write.
 *
 * The same reasoning gives the same answer twice: a key that records use is not worth backing up and
 * must not ask for a backup.
 *
 * ### Why this list is not upstream's
 *
 * `Settings.reloadOnChanged` holds almost the same set, and it is private, in an upstream file, and
 * answers a different question — whether a change means `SettingsValues` has to be rebuilt. Widening
 * it to serve this would be an edit to an upstream file for a fork feature's benefit, which the work
 * rules push back on, and it would tie two unrelated decisions together.
 *
 * So the fork keeps its own and `BackupKeysTest` pins them together by reflection: every key upstream
 * treats as not worth a reload, this treats as not configuration. If upstream adds a sixth, the test
 * says so rather than the backup quietly carrying it.
 */
object BackupKeys {

    /** Keys that are records of use rather than configuration, matched whole. */
    private val notConfiguration = setOf(
        Settings.PREF_RECENT_EMOJIS,
        Settings.PREF_LAST_SHOWN_EMOJI_CATEGORY_ID,
        Settings.PREF_LAST_SHOWN_EMOJI_CATEGORY_PAGE_ID,
        Settings.PREF_SELECTED_SUBTYPE,
        Settings.PREF_DONT_SHOW_MISSING_DICTIONARY_DIALOG,
    )

    /** The same, matched by prefix: one key per app and per window position, so they cannot be named. */
    private val notConfigurationPrefixes = listOf(
        Settings.PREF_SAVED_APP_SUBTYPE_PREFIX,
        "floating_pos",
    )

    /**
     * True when this preference is part of what the keyboard is set up to do, rather than a note of
     * what was done with it.
     */
    fun isConfiguration(key: String): Boolean =
        key !in notConfiguration && notConfigurationPrefixes.none { key.startsWith(it) }

    /** The preferences an automatic backup carries, from everything [android.content.SharedPreferences.getAll] holds. */
    fun configurationOnly(all: Map<String, Any?>): Map<String, Any?> =
        all.filterKeys { isConfiguration(it) }
}
