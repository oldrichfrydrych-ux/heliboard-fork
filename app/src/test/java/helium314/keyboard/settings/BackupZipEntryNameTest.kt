// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import helium314.keyboard.settings.preferences.backupFilePatterns
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * That the backup patterns match the names a backup actually contains.
 *
 * A zip entry name is separated by `/` -- the format says so, whatever the host's separator is.
 * The restore side matches these patterns against `ZipEntry.name`, so they have to be `/`-shaped.
 *
 * The write side matches the same patterns against a *filesystem* relative path, which is why
 * `File.separator` was reached for: on Android the two coincide and either spelling works. They do
 * not coincide everywhere, and no single `File.separator` spelling can serve both uses -- so the
 * zip name is normalised to `/` at the one point where a file path becomes an entry name, and
 * these patterns speak `/` only.
 *
 * `"clipboard/.*"` in that list was already written with a literal `/`, which is the same
 * conclusion reached once and not carried through.
 */
@RunWith(RobolectricTestRunner::class)
class BackupZipEntryNameTest {

    /** One per pattern in the list that names a directory. */
    private val namesABackupContains = listOf(
        "blacklists/en.txt",
        "layouts/custom.foo.json",
        "dicts/en_US/main_user.dict",
        "UserHistoryDictionary.en/UserHistoryDictionary.en.body",
        "clipboard/db",
    )

    @Test fun thePatternsMatchTheEntryNamesABackupContains() {
        namesABackupContains.forEach { name ->
            assertTrue(
                backupFilePatterns.any { name.matches(it) },
                "no backup pattern matches the entry name \"$name\"",
            )
        }
    }
}
