// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import helium314.keyboard.latin.utils.LayoutUtilsCustom
import java.io.File

/**
 * A relative file path as it goes into the backup.
 *
 * Zip entry names are separated by `/` by the format's own definition, whatever the host's
 * `File.separator` is — so this is the one point where a file path becomes an entry name, and it
 * normalises. Everything downstream, the pattern lists included, then speaks `/` only.
 *
 * Without it the patterns had to use `File.separator`, because the write side matches them against
 * a filesystem path while the restore side matches them against `ZipEntry.name`. On Android the two
 * coincide and that worked; nowhere else does it, and there the list does not merely fail to match —
 * `"UserHistoryDictionary.*\UserHistoryDictionary..."` is an illegal escape, so building it throws
 * `PatternSyntaxException`.
 */
fun String.asZipEntryName() = replace(File.separatorChar, '/')

/**
 * What a backup is made of.
 *
 * Lifted out of `settings/preferences/BackupRestorePreference.kt` so the automatic backup writes the
 * identical format — the assignment requires that the existing restore reads it, and the surest way
 * to keep two writers producing one format is to have one list.
 *
 * Moving these out also takes fork-added lines out of an upstream file, which is the direction
 * `notes/2026-12-18-upstream-merge-dry-run.md` argues for.
 */
object BackupContents {

    /** Named because two lists subtract it and a typo in either would be invisible. */
    private const val CLIPBOARD_PATTERN = "clipboard/.*"

    /** Everything the manual backup takes. Unchanged, and still what restore matches against. */
    val everything by lazy { listOf(
        "blacklists/.*\\.txt".toRegex(),
        "layouts/.*${LayoutUtilsCustom.CUSTOM_LAYOUT_PREFIX}+\\..{0,4}".toRegex(), // can't expect a period at the end, as this would break restoring older backups
        "dicts/.*/.*user\\.dict".toRegex(),
        "UserHistoryDictionary.*/UserHistoryDictionary.*\\.(body|header)".toRegex(),
        "custom_background_image.*".toRegex(),
        "custom_font".toRegex(),
        "custom_emoji_font".toRegex(),
        "clipboard/.*".toRegex(),
    ) }

    /**
     * What the automatic backup takes: configuration, and nothing that records what was typed or
     * pasted.
     *
     * Olda's ruling of 2026-12-18, following #23 to the letter — so the learned words and the
     * clipboard history are absent. The clipboard database is not a pattern at all but a separate
     * zip entry, and the writer leaves that out too.
     *
     * **The `user.dict` files are taken**, which that ruling left out by mistaking them for the
     * personal dictionary. They are dictionaries the user *imported* (`main_user.dict`,
     * `ngram_user.dict`, see `NewDictionaryDialog`): nothing in them was typed, and Czech is not in
     * the APK, so without them a restore on a new phone gives a keyboard that knows no Czech.
     *
     * Derived from [everything] by removing two, rather than written out again, so a pattern added
     * upstream arrives here as well and has to be considered. An independent list would quietly keep
     * taking the old set while the manual backup grew.
     */
    val configurationOnly by lazy {
        // A pattern upstream renames is a pattern this no longer subtracts, and the backup would
        // quietly start carrying what was typed. Checked here rather than left to a test, because
        // this is the one place that knows both lists.
        require(excludedFromConfiguration.all { pattern -> everything.any { it.pattern == pattern } }) {
            "BackupContents.everything no longer holds $excludedFromConfiguration"
        }
        everything.filterNot { it.pattern in excludedFromConfiguration }
    }

    private val excludedFromConfiguration = setOf(
        "UserHistoryDictionary.*/UserHistoryDictionary.*\\.(body|header)",
        CLIPBOARD_PATTERN,
    )

    /**
     * What the encrypted backup takes: only what records what was typed.
     *
     * Olda reversed his 2026-12-18 no on 2026-12-29 -- learned words may leave the phone, in a file
     * encrypted under a password he types. See
     * `docs/superpowers/specs/2026-12-29-encrypted-learned-words-backup-design.md`.
     *
     * Derived as the remainder: whatever [everything] holds that [configurationOnly] does not, less
     * the clipboard. So the two lists together are [everything] minus `clipboard/.*` by
     * construction, not by a third list that could drift from both.
     *
     * What that does **not** do is notice a pattern upstream adds. Such a pattern is not subtracted
     * from [configurationOnly], so it lands there and is therefore absent from here, silently and
     * with every test still green. The direction is the safe one -- a new kind of file goes to the
     * backup that was always allowed to hold everything, never to this one -- but it does mean a
     * merge that adds a pattern has to be read, not trusted. A *renamed* pattern is caught, by the
     * `require` above and by three tests.
     *
     * The clipboard history stays out of this backup as it stays out of the automatic one. It is
     * the one place where a pasted password or code ends up, and it is not a learned word.
     *
     * This is only half of what the backup carries: the personal dictionary is not in the
     * keyboard's files at all, and travels as its own entry -- see [PersonalDictionaryEntries].
     */
    val learnedWords by lazy {
        val configuration = configurationOnly.mapTo(mutableSetOf()) { it.pattern }
        everything.filterNot { it.pattern in configuration || it.pattern == CLIPBOARD_PATTERN }
    }
}
