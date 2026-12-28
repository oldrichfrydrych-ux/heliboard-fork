// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.content.SharedPreferences
import androidx.core.content.edit
import java.io.File

/**
 * The app's own directories while a backup is unpacked into them.
 *
 * Each is moved aside, so that a restore which fails half-way can be undone by moving it back. What
 * the restore used to do on *success* was delete them -- and with them everything the backup had
 * never held. For the automatic backup that is every learned word, and it was the imported Czech
 * dictionary, which is not in the APK and does not come back by itself. [keep] carries those over
 * first.
 *
 * Both directories go through the same three steps on purpose. The device-protected one used to be
 * renamed to itself by a typo inherited from upstream, so it was never set aside, and a failed
 * restore deleted it: background image, fonts and statistics.
 */
internal class RestoreFiles(directories: List<File>) {

    // Distinct because the two are one place where the platform honours the manifest's
    // defaultToDeviceProtectedStorage. It does not on Android 16.
    private val moved = directories.distinctBy { it.canonicalPath }
        .map { it to File(it.absolutePath + "2") }

    /** Moves everything aside. Throws before anything was touched, or with it all put back. */
    fun setAside() {
        // Left by a restore the process did not survive, and possibly the only copy.
        for ((directory, aside) in moved) keepMissing(aside, directory)
        val done = mutableListOf<Pair<File, File>>()
        for (pair in moved) {
            val (directory, aside) = pair
            if (directory.exists() && !directory.renameTo(aside)) {
                done.forEach { (d, a) -> putBack(d, a) }
                throw IllegalStateException("could not set ${directory.name} aside")
            }
            done.add(pair)
        }
    }

    /** The backup is in place: keeps what it did not contain, and drops what it replaced. */
    fun keep() = moved.forEach { (directory, aside) -> keepMissing(aside, directory) }

    /** The backup could not be read: everything as it was. */
    fun undo() = moved.forEach { (directory, aside) -> putBack(directory, aside) }

    private fun putBack(directory: File, aside: File) {
        if (!aside.exists()) return
        directory.deleteRecursively()
        aside.renameTo(directory)
    }

    /** Moves every file of [from] that [to] lacks, then deletes [from]. */
    private fun keepMissing(from: File, to: File) {
        if (!from.exists()) return
        from.walkTopDown().filter { it.isFile }.toList().forEach { file ->
            val target = File(to, file.relativeTo(from).path)
            if (target.exists()) return@forEach
            target.parentFile?.mkdirs()
            // The rename is within one directory's parent, so it does not fail for a reason that
            // copying would survive -- except where a filesystem says otherwise. Losing the file is
            // the one outcome not allowed here.
            if (!file.renameTo(target)) file.copyTo(target)
        }
        from.deleteRecursively()
    }

    companion object {
        /**
         * Puts back the automatic backup's own settings after a restore replaced the preferences.
         *
         * They are never in an automatic backup, so clearing the preferences lost the folder and
         * switched the feature off without a word. This phone's choice wins over one from a manual
         * backup too: the permission to write to a folder belongs to the phone it was granted on.
         */
        fun keepBackupSettings(before: Map<String, Any?>, prefs: SharedPreferences) = prefs.edit {
            for ((key, value) in before) {
                if (!key.startsWith(AUTO_BACKUP_PREFIX)) continue
                when (value) {
                    is String -> putString(key, value)
                    is Long -> putLong(key, value)
                }
            }
        }
    }
}
