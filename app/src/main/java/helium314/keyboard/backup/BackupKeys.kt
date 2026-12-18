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
/** Every preference this feature keeps for itself starts with this. */
const val AUTO_BACKUP_PREFIX = "auto_backup_"

object BackupKeys {

    /** Keys that are records of use rather than configuration, matched whole. */
    private val notConfiguration = setOf(
        Settings.PREF_RECENT_EMOJIS,
        Settings.PREF_LAST_SHOWN_EMOJI_CATEGORY_ID,
        Settings.PREF_LAST_SHOWN_EMOJI_CATEGORY_PAGE_ID,
        Settings.PREF_SELECTED_SUBTYPE,
        Settings.PREF_DONT_SHOW_MISSING_DICTIONARY_DIALOG,
    )

    /**
     * The same, matched by prefix: one key per app and per window position, so they cannot be named
     * -- and this feature's own bookkeeping, which is the one that would have been a loop.
     *
     * [AutoBackup] records the time of the last success and the last error in these same
     * preferences. Were those configuration, writing one would satisfy the listener, which would
     * schedule a backup, which on finishing would write one again: a backup every thirty seconds for
     * ever, from a feature whose entire purpose is to be unobtrusive. They are also not
     * configuration in the plain sense -- they are a record of what happened.
     */
    private val notConfigurationPrefixes = listOf(
        Settings.PREF_SAVED_APP_SUBTYPE_PREFIX,
        "floating_pos",
        AUTO_BACKUP_PREFIX,
    )

    /**
     * True when this preference is part of what the keyboard is set up to do, rather than a note of
     * what was done with it.
     */
    fun isConfiguration(key: String): Boolean =
        key !in notConfiguration && notConfigurationPrefixes.none { key.startsWith(it) }

    /**
     * The preferences an automatic backup carries, from everything `SharedPreferences.getAll` holds.
     *
     * Nullable keys in the result only because `settingsToJsonStream` takes `Map<String?, Any?>`,
     * and Kotlin maps are invariant in their key, so a `Map<String, Any?>` will not pass. Built this
     * way rather than cast at the call site.
     */
    fun configurationOnly(all: Map<String, Any?>): Map<String?, Any?> =
        buildMap { for ((key, value) in all) if (isConfiguration(key)) put(key, value) }
}
