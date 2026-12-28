// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * That a backup which could not be finished does not stay in the folder.
 *
 * The file is created before anything is written to it, so a failure half-way left a zip that looks
 * like a backup, counts as one of the five that are kept, and pushes a good one out.
 */
class BackupFileTest {

    private class FullDisk : OutputStream() {
        override fun write(b: Int) = throw IOException("no space left")
    }

    @Test fun aFailedWriteDeletesTheFileItStarted() {
        var deleted = false

        val error = assertFailsWith<IOException> {
            BackupFolder.fill(open = { FullDisk() }, discard = { deleted = true }) { it.write(1) }
        }

        assertTrue(deleted, "the unfinished backup was left in the folder")
        assertEquals("no space left", error.message, "the reason has to reach the settings screen")
    }

    @Test fun aFileThatCannotBeOpenedIsDeletedToo() {
        var deleted = false
        assertFailsWith<IllegalStateException> {
            BackupFolder.fill(open = { null }, discard = { deleted = true }) { }
        }
        assertTrue(deleted)
    }

    /** The provider may refuse the delete as well; what went wrong first is what matters. */
    @Test fun aFailedDeleteDoesNotHideWhyTheWriteFailed() {
        val error = assertFailsWith<IOException> {
            BackupFolder.fill(open = { FullDisk() }, discard = { throw SecurityException("no") }) { it.write(1) }
        }
        assertEquals("no space left", error.message)
    }

    @Test fun aFinishedBackupIsKept() {
        var deleted = false
        val out = ByteArrayOutputStream()

        BackupFolder.fill(open = { out }, discard = { deleted = true }) { it.write(7) }

        assertFalse(deleted)
        assertEquals(listOf<Byte>(7), out.toByteArray().toList())
    }
}
