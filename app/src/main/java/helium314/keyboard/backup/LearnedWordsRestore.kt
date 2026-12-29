// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.content.Context
import helium314.keyboard.settings.preferences.restoreBackup
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Restores a file written by [LearnedWordsWriter].
 *
 * The order here is the phase's own requirement -- a wrong password or a damaged file must overwrite
 * nothing -- and it is the reason this is not simply `restoreBackup` with a decrypting stream in
 * front of it:
 *
 * 1. decrypt the whole file into the cache directory, which throws on a password that does not
 *    open it or a tag that does not verify, while the keyboard's own files have not been touched;
 * 2. only then hand the zip to [restoreBackup], which moves the existing files aside and puts them
 *    back itself if anything goes wrong from there;
 * 3. then the personal dictionary, which is not in those files at all;
 * 4. delete the cache copy whichever way it ended.
 *
 * A backup from a phone that has learned nothing holds the personal entry and no file. [restoreBackup]
 * would call that "nothing to restore" and throw, so this checks what is in the zip first and skips
 * that call rather than reporting a failure for a backup that is merely empty.
 */
object LearnedWordsRestore {

    /** The file holds neither learned words nor a personal dictionary. */
    class NothingToRestore : Exception("the file holds nothing this restore knows")

    private const val CACHE_NAME = "learned-restore.zip"

    /**
     * Restores from [open], a stream of a file written by [LearnedWordsWriter.write].
     *
     * @return how many words were added to the personal dictionary; the history is not counted.
     * @throws EncryptedBackup.NotABackup if this is not such a file, before a key is derived.
     * @throws EncryptedBackup.WrongPasswordOrDamaged if it does not open, before anything is touched.
     * @throws NothingToRestore if it opens but holds nothing of ours.
     */
    fun restore(context: Context, password: CharArray, open: () -> InputStream?): Int {
        val plain = File(context.cacheDir, CACHE_NAME)
        // A copy left by a restore the system killed part-way: device-protected storage is readable
        // before the phone is unlocked, so it does not wait for the next `finally`.
        plain.delete()
        try {
            val source = open() ?: throw IOException("could not open the backup")
            source.use { input ->
                FileOutputStream(plain).use { out -> EncryptedBackup.decrypt(password, input, out) }
            }

            val (names, personalJson) = contents(plain)
            val learned = names.any { name -> BackupContents.learnedWords.any { name.matches(it) } }
            if (personalJson == null && !learned) throw NothingToRestore()

            // Parsed before anything is touched. It throws on a personal entry this version cannot
            // read, and after `restoreBackup` that throw would land with the files already replaced.
            val words = personalJson?.let { PersonalDictionaryEntries.fromJson(it) }.orEmpty()

            if (learned) restoreBackup(context) { FileInputStream(plain) }

            return PersonalDictionaryEntries.write(context, words)
        } finally {
            plain.delete()
        }
    }

    /** Every entry name in the zip, and the personal dictionary's own entry if it holds one. */
    private fun contents(zip: File): Pair<List<String>, String?> {
        val names = mutableListOf<String>()
        var personal: String? = null
        ZipInputStream(FileInputStream(zip).buffered()).use { stream ->
            while (true) {
                val entry = stream.nextEntry ?: break
                names.add(entry.name)
                if (entry.name == PersonalDictionaryEntries.ENTRY_NAME) {
                    personal = stream.readBytes().decodeToString()
                }
                stream.closeEntry()
            }
        }
        return names to personal
    }
}
