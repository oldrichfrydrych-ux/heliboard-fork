// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * That an encrypted backup opens with its own password and with nothing else, and that a file which
 * fails to open writes no plaintext at all.
 *
 * The last part is the point. `CipherInputStream` hides `AEADBadTagException`: it returns the
 * plaintext it managed to decrypt and reports no error, so a tampered backup would come back as
 * silently truncated data and be restored. [aFlippedByteInTheBodyIsRefused] is the test that holds
 * the implementation to `Cipher.doFinal` instead.
 */
class EncryptedBackupTest {

    private val password = "správné heslo".toCharArray()
    private val body = "the quick brown fox ěščřžýáíé".toByteArray()

    private fun sealed(
        password: CharArray = this.password,
        iterations: Int = 1_000,
        content: ByteArray = body,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        EncryptedBackup.encrypt(password, out, iterations) { it.write(content) }
        return out.toByteArray()
    }

    private fun opened(file: ByteArray, password: CharArray = this.password): ByteArray {
        val out = ByteArrayOutputStream()
        EncryptedBackup.decrypt(password, ByteArrayInputStream(file), out)
        return out.toByteArray()
    }

    @Test fun aBackupOpensWithItsOwnPassword() {
        assertContentEquals(body, opened(sealed()))
    }

    @Test fun aCzechPasswordRoundTrips() {
        val czech = "heslíčko sněží".toCharArray()
        assertContentEquals(body, opened(sealed(password = czech), password = czech))
    }

    @Test fun anEmptyBodyRoundTrips() {
        assertContentEquals(ByteArray(0), opened(sealed(content = ByteArray(0))))
    }

    @Test fun twoBackupsOfTheSameBodyDiffer() {
        // A fresh salt and IV each time, or two files would leak that they hold the same thing.
        assertTrue(!sealed().contentEquals(sealed()))
    }

    @Test fun theWrongPasswordIsRefusedAndWritesNothing() {
        val file = sealed()
        val out = ByteArrayOutputStream()
        assertFailsWith<EncryptedBackup.WrongPasswordOrDamaged> {
            EncryptedBackup.decrypt("špatné heslo".toCharArray(), ByteArrayInputStream(file), out)
        }
        assertEquals(0, out.size(), "a refused backup must not write a single byte")
    }

    @Test fun aFlippedByteInTheBodyIsRefused() {
        val file = sealed()
        file[file.size - 20] = (file[file.size - 20].toInt() xor 0x01).toByte()
        val out = ByteArrayOutputStream()
        assertFailsWith<EncryptedBackup.WrongPasswordOrDamaged> {
            EncryptedBackup.decrypt(password, ByteArrayInputStream(file), out)
        }
        assertEquals(0, out.size(), "a tampered backup must not write a single byte")
    }

    @Test fun aTruncatedFileIsRefused() {
        val file = sealed().copyOf(sealed().size - 8)
        assertFailsWith<EncryptedBackup.WrongPasswordOrDamaged> { opened(file) }
    }

    @Test fun aFileCutInsideItsHeaderIsRefused() {
        assertFailsWith<EncryptedBackup.NotABackup> { opened(sealed().copyOf(12)) }
    }

    @Test fun aFileThatIsNotABackupIsRefusedDifferently() {
        // A zip, say -- the manual backup's own file, handed to the wrong restore.
        assertFailsWith<EncryptedBackup.NotABackup> { opened("PK\u0003\u0004and so on".toByteArray()) }
    }

    @Test fun anEmptyFileIsRefused() {
        assertFailsWith<EncryptedBackup.NotABackup> { opened(ByteArray(0)) }
    }

    @Test fun aStoredIterationCountIsHonoured() {
        // Written with a count the reader is never told, so it has to read it out of the file. If it
        // used its own default instead, the key would differ and the tag would fail.
        assertContentEquals(body, opened(sealed(iterations = 4_096)))
    }

    @Test fun aFileDemandingAbsurdWorkIsRefused() {
        // The count comes out of the file. Without a ceiling, a file claiming two billion rounds
        // would hold the restore for hours behind a dialog that cannot cancel it.
        val file = sealed()
        val absurd = EncryptedBackup.MAX_ITERATIONS + 1
        for (i in 0..3) file[EncryptedBackup.MAGIC.length + i] = (absurd ushr (24 - 8 * i)).toByte()
        assertFailsWith<EncryptedBackup.NotABackup> { opened(file) }
    }

    @Test fun theDefaultIterationCountIsNotFeeble() {
        assertTrue(EncryptedBackup.DEFAULT_ITERATIONS >= 200_000)
    }
}
