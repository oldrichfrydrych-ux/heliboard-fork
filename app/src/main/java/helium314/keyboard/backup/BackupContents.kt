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
        val excluded = setOf(
            "UserHistoryDictionary.*/UserHistoryDictionary.*\\.(body|header)",
            "clipboard/.*",
        )
        everything.filterNot { it.pattern in excluded }
    }

    /**
     * What the encrypted backup takes: only what records what was typed.
     *
     * Olda reversed his 2026-12-18 no on 2026-12-29 -- learned words may leave the phone, in a file
     * encrypted under a password he types. See
     * `docs/superpowers/specs/2026-12-29-encrypted-learned-words-backup-design.md`.
     *
     * Derived as the remainder: whatever [everything] holds that [configurationOnly] does not, less
     * the clipboard. So the two lists together are [everything] minus `clipboard/.*` by
     * construction, not by a third list that could drift from both -- and a pattern added upstream
     * lands in one of them and has to be considered here too.
     *
     * The clipboard history stays out of this backup as it stays out of the automatic one. It is
     * the one place where a pasted password or code ends up, and it is not a learned word.
     *
     * This is only half of what the backup carries: the personal dictionary is not in the
     * keyboard's files at all, and travels as its own entry -- see [PersonalDictionaryEntries].
     */
    val learnedWords by lazy {
        val configuration = configurationOnly.mapTo(mutableSetOf()) { it.pattern }
        everything.filterNot { it.pattern in configuration || it.pattern == "clipboard/.*" }
    }
}
