// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import android.os.Build
import android.provider.UserDictionary
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The halves of the encrypted backup that only a real device can decide: the personal dictionary
 * through Android's own provider, and a restore onto an install that has learned nothing.
 *
 * **This test adds words to the phone's personal dictionary and deletes them again.** They are
 * spelled so that nothing else could own them, and [tearDown] removes them whichever way the test
 * ended. Nothing here touches a word that was already there.
 *
 * [aRestoreOntoACleanInstallPutsEverythingBack] is the phase's own fourth task -- restore on a clean
 * install, not only on the phone that wrote the backup. It **runs on an emulator and nowhere
 * else**, because a restore moves the whole of `filesDir` aside and a test is no reason to carry
 * that risk over a real phone's dictionaries, fonts and layouts. On Olda's phone it reports as
 * skipped, which is correct rather than a gap.
 */
@RunWith(JUnit4::class)
class EncryptedBackupOnDeviceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val password = "heslíčko na zálohu".toCharArray()

    /** Spelled so that no real personal dictionary could already hold them. */
    private val ours = listOf(
        PersonalWord("zzztactusbackupword", frequency = 250, locale = "cs_CZ"),
        PersonalWord("zzztactusshortcut", shortcut = "zzzkb", frequency = 100, locale = null),
    )

    @After fun tearDown() {
        for (word in ours) {
            runCatching {
                context.contentResolver.delete(
                    UserDictionary.Words.CONTENT_URI,
                    "${UserDictionary.Words.WORD}=?",
                    arrayOf(word.word),
                )
            }
        }
        File(context.cacheDir, "learned-restore.zip").delete()
    }

    /** `ranchu` is the modern Android emulator, `goldfish` the older one. */
    private fun onAnEmulator(): Boolean =
        Build.HARDWARE in setOf("goldfish", "ranchu") ||
            Build.FINGERPRINT.startsWith("generic") ||
            Build.FINGERPRINT.contains("emulator") ||
            Build.PRODUCT.contains("sdk")

    private fun ourWordsInTheProvider() =
        PersonalDictionaryEntries.read(context).filter { it.word.startsWith("zzztactus") }

    @Test fun thePersonalDictionaryRoundTripsThroughTheProvider() {
        assertEquals(emptyList(), ourWordsInTheProvider(), "the phone already holds the test words")

        assertEquals(2, PersonalDictionaryEntries.write(context, ours), "both should be new")
        assertEquals(ours.toSet(), ourWordsInTheProvider().toSet())

        // The second restore of the same backup must not leave two rows where there was one.
        assertEquals(0, PersonalDictionaryEntries.write(context, ours), "nothing should be new now")
        assertEquals(2, ourWordsInTheProvider().size)
    }

    @Test fun aWrongPasswordChangesNothingOnTheDevice() {
        val sealed = ByteArrayOutputStream()
        LearnedWordsWriter.write(context.filesDir, ours, password, sealed)

        assertFailsWith<EncryptedBackup.WrongPasswordOrDamaged> {
            LearnedWordsRestore.restore(context, "jiné heslo".toCharArray()) {
                ByteArrayInputStream(sealed.toByteArray())
            }
        }

        assertEquals(emptyList(), ourWordsInTheProvider(), "a refused restore must add no words")
        assertTrue(
            !File(context.cacheDir, "learned-restore.zip").exists(),
            "the cache copy must be gone",
        )
    }

    @Test fun aRestoreOntoACleanInstallPutsEverythingBack() {
        // An emulator, and nothing else. An empty `filesDir` was the first guard here and it is not
        // enough: a phone that has learned nothing yet still holds the hand-added Czech dictionary,
        // custom fonts and layouts, and `restoreBackup` sets the whole of `filesDir` aside. This
        // project has lost its app data to tooling twice; the daily driver is simply out of scope
        // for a test that moves that directory.
        assumeTrue(
            "not an emulator (hardware=${Build.HARDWARE}, fingerprint=${Build.FINGERPRINT}), " +
                "so this test will not move filesDir aside",
            onAnEmulator(),
        )
        val learned = context.filesDir.listFiles()?.filter { it.name.startsWith("UserHistoryDictionary") }.orEmpty()
        assumeTrue(
            "this install has learned words of its own, so this test will not restore over them",
            learned.isEmpty(),
        )

        // A backup of a clean install: the personal words, and one history file we put there.
        val history = File(context.filesDir, "UserHistoryDictionary.cs/UserHistoryDictionary.cs.body")
        history.parentFile?.mkdirs()
        history.writeText("learned on the phone that wrote the backup")
        val sealed = ByteArrayOutputStream()
        try {
            LearnedWordsWriter.write(context.filesDir, ours, password, sealed)
        } finally {
            history.parentFile?.deleteRecursively()
        }

        val added = LearnedWordsRestore.restore(context, password) {
            ByteArrayInputStream(sealed.toByteArray())
        }

        try {
            assertEquals("learned on the phone that wrote the backup", history.takeIf { it.isFile }?.readText())
            assertEquals(2, added)
            assertEquals(ours.toSet(), ourWordsInTheProvider().toSet())
        } finally {
            history.parentFile?.deleteRecursively()
        }
    }
}
