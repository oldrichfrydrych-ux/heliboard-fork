// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes the encrypted backup: the typed-word history out of the keyboard's files, and the personal
 * dictionary read from Android's own provider, as one file under a password.
 *
 * Inside the encryption the format is the zip the existing restore already reads, with the same
 * entry names [BackupWriter] makes -- so `restoreBackup` puts the history back, and
 * `LearnedWordsRestore` only has to decrypt. The one entry that restore does not know is
 * [PersonalDictionaryEntries.ENTRY_NAME], which it ignores as it ignores anything else it cannot
 * match, and which `LearnedWordsRestore` reads for itself.
 *
 * Takes a [File] rather than a `Context` so the test can hand it a directory it built, and so the
 * part of this that does the work has nothing Android in it.
 */
object LearnedWordsWriter {

    /**
     * Zips what was learned into [out], encrypted under [password]. The caller owns and closes
     * [out].
     *
     * [protectedFilesDir] is `DeviceProtectedUtils.getFilesDir`, whose entries go in under `unprotected/`
 * as the manual backup writes them. Android 16 does not honour `defaultToDeviceProtectedStorage`
 * (see `RestoreFiles`), so the two directories can differ and a history under the other one would
 * otherwise be left out of the backup without a word. It is nullable only so a test can leave it
 * out.
 *
 * [personal] comes from [PersonalDictionaryEntries.read], which needs a `Context`; it is passed
     * in rather than read here so this stays testable and the caller decides when to touch the
     * provider.
     *
     * [iterations] is for the tests, which would otherwise spend a second a file deriving keys.
     */
    fun write(
        filesDir: File,
        personal: List<PersonalWord>,
        password: CharArray,
        out: OutputStream,
        iterations: Int = EncryptedBackup.DEFAULT_ITERATIONS,
        protectedFilesDir: File? = null,
    ) {
        EncryptedBackup.encrypt(password, out, iterations) { plain ->
            ZipOutputStream(plain).use { zip ->
                copyLearned(zip, filesDir) { it }
                if (protectedFilesDir != null && protectedFilesDir != filesDir) {
                    copyLearned(zip, protectedFilesDir) { "unprotected/$it" }
                }

                zip.putNextEntry(ZipEntry(PersonalDictionaryEntries.ENTRY_NAME))
                zip.write(PersonalDictionaryEntries.toJson(personal).toByteArray())
                zip.closeEntry()
            }
        }
    }

    private fun copyLearned(zip: ZipOutputStream, dir: File, name: (String) -> String) {
        val base = dir.path + File.separator
        dir.walk().forEach { file ->
            if (!file.isFile) return@forEach
            val relative = file.path.replace(base, "").asZipEntryName()
            if (BackupContents.learnedWords.none { relative.matches(it) }) return@forEach
            zip.putNextEntry(ZipEntry(name(relative)))
            FileInputStream(file).buffered().use { it.copyTo(zip, 1024) }
            zip.closeEntry()
        }
    }
}
