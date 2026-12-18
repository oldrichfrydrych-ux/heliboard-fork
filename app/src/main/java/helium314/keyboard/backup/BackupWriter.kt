// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.content.Context
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.protectedPrefs
import helium314.keyboard.settings.preferences.PREFS_FILE_NAME
import helium314.keyboard.settings.preferences.PROTECTED_PREFS_FILE_NAME
import helium314.keyboard.settings.preferences.settingsToJsonStream
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes the automatic backup: the same zip the manual one writes, minus everything that records
 * what was typed or pasted.
 *
 * The format is deliberately not new. `BackupRestorePreference`'s restore reads whatever this
 * produces, which is what the assignment asks for, and that only holds while the entry names, the
 * `unprotected` prefix and the two preference files stay exactly as the manual writer makes them.
 *
 * It does not write the clipboard database. That is not a pattern in [BackupContents] but a separate
 * entry in the manual writer, so leaving it out is an omission here rather than one there.
 */
object BackupWriter {

    /**
     * Zips the configuration into [out], which the caller owns and closes.
     *
     * Runs wherever it is called, which must never be the keyboard's own thread — see
     * [BackupJobService], the only caller that matters.
     */
    fun writeConfiguration(context: Context, out: OutputStream) {
        val filesDir = context.filesDir ?: return
        val protectedFilesDir = DeviceProtectedUtils.getFilesDir(context)

        ZipOutputStream(out).use { zip ->
            copyMatching(zip, filesDir) { it.asZipEntryName() }
            copyMatching(zip, protectedFilesDir) { "unprotected/$it" }

            zip.putNextEntry(ZipEntry(PREFS_FILE_NAME))
            settingsToJsonStream(BackupKeys.configurationOnly(context.prefs().all), zip)
            zip.closeEntry()

            zip.putNextEntry(ZipEntry(PROTECTED_PREFS_FILE_NAME))
            settingsToJsonStream(BackupKeys.configurationOnly(context.protectedPrefs().all), zip)
            zip.closeEntry()
        }
    }

    private fun copyMatching(zip: ZipOutputStream, dir: File, name: (String) -> String) {
        val base = dir.path + File.separator
        dir.walk().forEach { file ->
            if (!file.isFile) return@forEach
            val relative = file.path.replace(base, "").asZipEntryName()
            if (BackupContents.configurationOnly.none { relative.matches(it) }) return@forEach
            zip.putNextEntry(ZipEntry(name(relative)))
            FileInputStream(file).buffered().use { it.copyTo(zip, 1024) }
            zip.closeEntry()
        }
    }
}
