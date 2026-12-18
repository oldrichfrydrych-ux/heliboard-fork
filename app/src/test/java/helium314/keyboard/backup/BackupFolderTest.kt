// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which files the automatic backup may delete.
 *
 * This is the part of the feature that can throw away someone's files, so it is the part that is
 * pure and tested. The folder is Olda's and may hold anything.
 */
class BackupFolderTest {

    @Test fun keepsTheFiveNewestAndDeletesTheRest() {
        val existing = (1..8).map { "tactus-backup-2026121%d-120000.zip".format(it) }
        val deleted = BackupFolder.namesToDelete(existing, keep = 5)
        assertEquals(
            listOf(
                "tactus-backup-20261211-120000.zip",
                "tactus-backup-20261212-120000.zip",
                "tactus-backup-20261213-120000.zip",
            ),
            deleted,
        )
    }

    @Test fun deletesNothingWhileThereAreFiveOrFewer() {
        val existing = (1..5).map { "tactus-backup-2026121%d-120000.zip".format(it) }
        assertTrue(BackupFolder.namesToDelete(existing, keep = 5).isEmpty())
    }

    /** The one that matters. */
    @Test fun neverTouchesAFileThisFeatureDidNotWrite() {
        val existing = listOf(
            "holiday-photos.zip",
            "passwords.kdbx",
            "backup.zip",
            "tactus-backup-20261201-120000.zip",
            "tactus-backup-20261202-120000.zip",
            "tactus-backup-20261203-120000.zip",
            "tactus-backup-20261204-120000.zip",
            "tactus-backup-20261205-120000.zip",
            "tactus-backup-20261206-120000.zip",
        )
        val deleted = BackupFolder.namesToDelete(existing, keep = 5)
        assertEquals(listOf("tactus-backup-20261201-120000.zip"), deleted)
    }

    @Test fun recognisesOnlyItsOwnFiles() {
        assertTrue(BackupFolder.isOurs("tactus-backup-20261201-120000.zip"))
        assertFalse(BackupFolder.isOurs("tactus-backup-20261201-120000.zip.bak"))
        assertFalse(BackupFolder.isOurs("my-tactus-backup-20261201-120000.zip"))
        assertFalse(BackupFolder.isOurs("backup.zip"))
    }

    /** Sorting the names has to sort by time, or pruning deletes the wrong five. */
    @Test fun theNameSortsByTime() {
        val earlier = BackupFolder.nameFor(java.util.Date(1_000_000_000_000))
        val later = BackupFolder.nameFor(java.util.Date(1_700_000_000_000))
        assertTrue(earlier < later, "$earlier should sort before $later")
    }
}
