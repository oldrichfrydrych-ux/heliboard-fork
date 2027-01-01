// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.preferences.restoreBackup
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
import kotlin.test.assertFalse

/**
 * That restoring a backup does not destroy what the backup never held.
 *
 * The restore moved the whole of `filesDir` aside, unpacked the zip in its place and deleted the
 * old one. For a manual backup that is nearly right, because it holds nearly everything. For the
 * automatic one it threw away every learned word and, on this keyboard, the only copy of the Czech
 * dictionary.
 */
@RunWith(RobolectricTestRunner::class)
class RestoreTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val files: File get() = context.filesDir
    private val protectedFiles: File get() = DeviceProtectedUtils.getFilesDir(context)

    private val snippetsKey = "text_expander_snippets_json"
    private val dictionary = "dicts/cs/main_user.dict"
    private val history = "UserHistoryDictionary.cs.dict/UserHistoryDictionary.cs.dict.body"

    @Before fun clear() {
        files.listFiles()?.forEach { it.deleteRecursively() }
        protectedFiles.listFiles()?.forEach { it.deleteRecursively() }
        context.prefs().edit().clear().commit()
    }

    private fun File.put(name: String, text: String) =
        File(this, name).apply { parentFile?.mkdirs(); writeText(text) }

    private fun File.text(name: String) = File(this, name).takeIf { it.isFile }?.readText()

    private fun automaticBackup() =
        ByteArrayOutputStream().also { BackupWriter.writeConfiguration(context, it) }.toByteArray()

    private fun restore(zip: ByteArray) = restoreBackup(context) { ByteArrayInputStream(zip) }

    @Test fun anImportedDictionaryComesBackFromAnAutomaticBackup() {
        files.put(dictionary, "czech")
        val zip = automaticBackup()
        File(files, "dicts").deleteRecursively()

        restore(zip)

        assertEquals("czech", files.text(dictionary))
    }

    @Test fun whatTheBackupDoesNotHoldIsStillThereAfterwards() {
        val zip = automaticBackup() // before any of these exist, so it holds none of them
        files.put(dictionary, "czech")
        files.put(history, "learned")
        files.put("swipe-index.bin", "index")
        protectedFiles.put("typing-stats.json", "[]")

        restore(zip)

        assertEquals("czech", files.text(dictionary), "the imported dictionary is gone")
        assertEquals("learned", files.text(history), "the learned words are gone")
        assertEquals("index", files.text("swipe-index.bin"), "the swipe index is gone")
        assertEquals("[]", protectedFiles.text("typing-stats.json"), "the statistics are gone")
    }

    @Test fun whatTheBackupHoldsReplacesWhatWasThere() {
        files.put(dictionary, "from the backup")
        val zip = automaticBackup()
        files.put(dictionary, "newer")

        restore(zip)

        assertEquals("from the backup", files.text(dictionary))
    }

    /** It is never written to a backup, so clearing the preferences turned the feature off. */
    @Test fun theBackupFolderSurvives() {
        AutoBackup.setFolder(context, Uri.parse("content://tree/test"))
        context.prefs().edit().putString("theme_colors", "dark").commit()
        val zip = automaticBackup()
        context.prefs().edit().putString("theme_colors", "light").commit()

        restore(zip)

        assertEquals("content://tree/test", AutoBackup.folder(context)?.toString())
        assertEquals("dark", context.prefs().getString("theme_colors", null))
    }

    /** Picking the wrong zip must cost nothing. The device-protected half used to be deleted. */
    @Test fun aRestoreThatFailsLeavesEverythingAsItWas() {
        val notABackup = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { it.putNextEntry(ZipEntry("holiday.jpg")); it.closeEntry() }
        }.toByteArray()
        files.put(dictionary, "czech")
        files.put(history, "learned")
        protectedFiles.put("custom_background_image", "picture")
        context.prefs().edit().putString("theme_colors", "dark").commit()

        assertFails { restore(notABackup) }

        assertEquals("czech", files.text(dictionary))
        assertEquals("learned", files.text(history))
        assertEquals("picture", protectedFiles.text("custom_background_image"))
        assertEquals("dark", context.prefs().getString("theme_colors", null))
    }

    /**
     * It said "Backup restored" and left a list of snippets nobody could read or replace. The backup
     * is refused before it costs the snippets that are on the phone.
     */
    @Test fun aBackupWhoseSnippetsCannotBeReadChangesNothing() {
        context.prefs().edit().putString(snippetsKey, "[{\"trigger\":\";dk\",\"expansion\":\"D").commit()
        val damaged = automaticBackup()
        context.prefs().edit().clear()
            .putString(snippetsKey, "[{\"trigger\":\";adr\",\"expansion\":\"my address\"}]").commit()
        files.put(dictionary, "czech")

        assertFails { restore(damaged) }

        assertEquals(listOf(Snippet(";adr", "my address")), SnippetStore.getAll(context))
        assertEquals("czech", files.text(dictionary))
    }

    /** Reading them failed quietly, after the old ones had been cleared. */
    @Test fun aBackupWhoseSettingsCannotBeReadChangesNothing() {
        context.prefs().edit().putString("theme_colors", "dark").commit()
        val damaged = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use {
                it.putNextEntry(ZipEntry("preferences.json"))
                it.write("string settings\n{\"theme_colors\":\"li".toByteArray())
                it.closeEntry()
            }
        }.toByteArray()

        assertFails { restore(damaged) }

        assertEquals("dark", context.prefs().getString("theme_colors", null))
    }

    @Test fun nothingIsLeftBesideTheFilesAfterwards() {
        files.put(dictionary, "czech")
        restore(automaticBackup())

        assertFalse(File(files.absolutePath + "2").exists())
        assertFalse(File(protectedFiles.absolutePath + "2").exists())
    }
}
