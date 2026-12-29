// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * That the encrypted backup holds the typed-word history and the personal dictionary, and nothing
 * else out of the keyboard's files.
 */
class LearnedWordsWriterTest {

    private val password = "heslíčko".toCharArray()
    private val filesDir: File = createTempDirectory("learned-words").toFile()
    private val protectedFilesDir: File = createTempDirectory("learned-words-protected").toFile()

    @AfterTest fun tearDown() {
        filesDir.deleteRecursively()
        protectedFilesDir.deleteRecursively()
    }

    private fun file(path: String, content: String = "x") {
        val file = File(filesDir, path)
        file.parentFile?.mkdirs()
        file.writeText(content)
    }

    /** The entry names in the file, after decrypting it. */
    private fun entriesOf(
        personal: List<PersonalWord> = emptyList(),
        protected: File? = null,
    ): Map<String, String> {
        val sealed = ByteArrayOutputStream()
        LearnedWordsWriter.write(filesDir, personal, password, sealed, 1_000, protected)

        val zipped = ByteArrayOutputStream()
        EncryptedBackup.decrypt(password, ByteArrayInputStream(sealed.toByteArray()), zipped)

        return buildMap {
            ZipInputStream(ByteArrayInputStream(zipped.toByteArray())).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    put(entry.name, zip.readBytes().decodeToString())
                }
            }
        }
    }

    @Test fun theFileHoldsTheHistoryDirectoryAndThePersonalEntry() {
        file("UserHistoryDictionary.cs/UserHistoryDictionary.cs.body", "body")
        file("UserHistoryDictionary.cs/UserHistoryDictionary.cs.header", "header")

        val entries = entriesOf(personal = listOf(PersonalWord("Frýdrych", locale = "cs_CZ")))

        assertEquals("body", entries["UserHistoryDictionary.cs/UserHistoryDictionary.cs.body"])
        assertEquals("header", entries["UserHistoryDictionary.cs/UserHistoryDictionary.cs.header"])
        assertEquals(
            listOf(PersonalWord("Frýdrych", locale = "cs_CZ")),
            PersonalDictionaryEntries.fromJson(entries.getValue(PersonalDictionaryEntries.ENTRY_NAME)),
        )
    }

    @Test fun nothingElseFromFilesDirGetsIn() {
        file("UserHistoryDictionary.cs/UserHistoryDictionary.cs.body", "body")
        file("custom_font")                                   // configuration: the other backups take it
        file("clipboard/db")                                  // what was pasted: nobody takes it
        file("dicts/cs/main_user.dict")                       // imported, not learned
        file("UserHistoryDictionary.cs/something_else")        // in the directory, but not of it

        val entries = entriesOf()

        assertEquals(
            setOf("UserHistoryDictionary.cs/UserHistoryDictionary.cs.body", PersonalDictionaryEntries.ENTRY_NAME),
            entries.keys,
        )
    }

    @Test fun aPhoneThatLearnedNothingStillWritesAReadableFile() {
        val entries = entriesOf()
        assertEquals(setOf(PersonalDictionaryEntries.ENTRY_NAME), entries.keys)
        assertEquals(emptyList(), PersonalDictionaryEntries.fromJson(entries.getValue(PersonalDictionaryEntries.ENTRY_NAME)))
    }

    @Test fun theDeviceProtectedDirectoryGoesInUnderItsOwnPrefix() {
        // Android 16 does not honour defaultToDeviceProtectedStorage, so the two directories can
        // differ, and a history under the other one would otherwise be left out without a word.
        file("UserHistoryDictionary.cs/UserHistoryDictionary.cs.body", "unprotected storage")
        File(protectedFilesDir, "UserHistoryDictionary.en/UserHistoryDictionary.en.body").apply {
            parentFile?.mkdirs(); writeText("protected storage")
        }

        val entries = entriesOf(protected = protectedFilesDir)

        assertEquals("unprotected storage", entries["UserHistoryDictionary.cs/UserHistoryDictionary.cs.body"])
        assertEquals("protected storage", entries["unprotected/UserHistoryDictionary.en/UserHistoryDictionary.en.body"])
    }

    @Test fun theSameDirectoryTwiceIsNotWrittenTwice() {
        file("UserHistoryDictionary.cs/UserHistoryDictionary.cs.body", "once")
        val entries = entriesOf(protected = filesDir)
        assertEquals(
            setOf("UserHistoryDictionary.cs/UserHistoryDictionary.cs.body", PersonalDictionaryEntries.ENTRY_NAME),
            entries.keys,
        )
    }

    @Test fun theFileIsNotReadableWithoutThePassword() {
        file("UserHistoryDictionary.cs/UserHistoryDictionary.cs.body", "tajné slovo")
        val sealed = ByteArrayOutputStream()
        LearnedWordsWriter.write(filesDir, emptyList(), password, sealed, 1_000)
        assertTrue(
            !sealed.toByteArray().decodeToString().contains("tajné slovo"),
            "the words must not be legible in the file itself",
        )
    }
}
