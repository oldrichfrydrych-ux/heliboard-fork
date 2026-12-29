// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.prefs
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * That a restore of the encrypted backup puts the learned words back, and that a wrong password or
 * a damaged file changes nothing at all.
 *
 * The second half is the point of the whole phase: "a wrong password or a corrupt file overwrites
 * nothing". The order the implementation keeps -- decrypt to the cache first, and only then let
 * `restoreBackup` near the keyboard's files -- is what makes it true, and these tests are what hold
 * it there.
 */
@RunWith(RobolectricTestRunner::class)
class LearnedWordsRestoreTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val files: File get() = context.filesDir

    private val password = "heslíčko sněží".toCharArray()
    private val history = "UserHistoryDictionary.cs/UserHistoryDictionary.cs.body"

    @Before fun clear() {
        files.listFiles()?.forEach { it.deleteRecursively() }
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        context.prefs().edit().clear().commit()
    }

    private fun put(name: String, text: String) =
        File(files, name).apply { parentFile?.mkdirs(); writeText(text) }

    private fun text(name: String) = File(files, name).takeIf { it.isFile }?.readText()

    /** A backup of whatever is in `filesDir` right now. */
    private fun backup(personal: List<PersonalWord> = emptyList()) =
        ByteArrayOutputStream()
            .also { LearnedWordsWriter.write(files, personal, password, it, iterations = 1_000) }
            .toByteArray()

    private fun restore(file: ByteArray, password: CharArray = this.password) =
        LearnedWordsRestore.restore(context, password) { ByteArrayInputStream(file) }

    @Test fun aGoodFileRestoresTheHistory() {
        put(history, "learned")
        val file = backup()
        File(files, "UserHistoryDictionary.cs").deleteRecursively()

        restore(file)

        assertEquals("learned", text(history))
    }

    @Test fun theWrongPasswordLeavesTheHistoryAsItWas() {
        put(history, "learned on this phone")
        val file = backup()
        put(history, "learned since")

        assertFailsWith<EncryptedBackup.WrongPasswordOrDamaged> { restore(file, "jiné heslo".toCharArray()) }

        assertEquals("learned since", text(history), "a wrong password must change nothing")
    }

    @Test fun aDamagedFileLeavesTheHistoryAsItWas() {
        put(history, "learned on this phone")
        val file = backup()
        file[file.size - 20] = (file[file.size - 20].toInt() xor 0x01).toByte()
        put(history, "learned since")

        assertFailsWith<EncryptedBackup.WrongPasswordOrDamaged> { restore(file) }

        assertEquals("learned since", text(history))
    }

    @Test fun theManualBackupsOwnZipIsRefusedAsWhatItIs() {
        put(history, "learned")
        val zip = ByteArrayOutputStream().also { BackupWriter.writeConfiguration(context, it) }.toByteArray()

        assertFailsWith<EncryptedBackup.NotABackup> { restore(zip) }

        assertEquals("learned", text(history))
    }

    @Test fun theCacheCopyIsGoneAfterwards() {
        put(history, "learned")
        val good = backup()
        restore(good)
        assertTrue(context.cacheDir.walk().none { it.isFile }, "after a restore that worked")

        val damaged = good.copyOf(good.size - 8)
        runCatching { restore(damaged) }
        assertTrue(context.cacheDir.walk().none { it.isFile }, "after a restore that failed")
    }

    @Test fun aBackupFromAPhoneThatLearnedNothingRestoresWithoutFailing() {
        // Holds the personal entry and not one file, which `restoreBackup` would call nothing to
        // restore. The encrypted restore has to know better than to hand it over.
        val file = backup()
        put(history, "learned since")

        restore(file)

        assertEquals("learned since", text(history))
    }

    @Test fun aPersonalEntryThisVersionCannotReadLeavesTheHistoryAsItWas() {
        // The entry is parsed before restoreBackup is reached. Parsed after it, this throw would
        // land with the files already replaced -- which is the one thing the phase forbids.
        val sealed = ByteArrayOutputStream()
        EncryptedBackup.encrypt(password, sealed, 1_000) { plain ->
            ZipOutputStream(plain).use { zip ->
                zip.putNextEntry(ZipEntry(history))
                zip.write("from the backup".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry(PersonalDictionaryEntries.ENTRY_NAME))
                zip.write("{\"not\": \"a word list\"}".toByteArray())
                zip.closeEntry()
            }
        }
        put(history, "learned since")

        assertFails { restore(sealed.toByteArray()) }

        assertEquals("learned since", text(history))
    }

    @Test fun aCacheCopyLeftByAKilledRestoreIsNotLeftLying() {
        // cacheDir is device-protected storage here, which is readable before the phone is
        // unlocked, so a copy the system killed a restore in the middle of does not wait for the
        // next `finally`.
        val stale = File(context.cacheDir, "learned-restore.zip")
        stale.parentFile?.mkdirs()
        stale.writeText("plaintext from a restore that was killed")

        runCatching { restore(ByteArray(0)) }

        assertTrue(!stale.exists(), "the stale copy must be gone even though this restore failed")
    }

    @Test fun aFileWithNothingOfOursInItIsRefused() {
        val empty = ByteArrayOutputStream()
            .also { EncryptedBackup.encrypt(password, it, 1_000) { plain -> plain.write(ByteArray(0)) } }
            .toByteArray()

        assertFailsWith<LearnedWordsRestore.NothingToRestore> { restore(empty) }
    }
}
