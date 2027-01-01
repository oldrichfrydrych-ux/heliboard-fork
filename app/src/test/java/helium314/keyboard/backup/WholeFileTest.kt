// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

/** That a file which cannot be written whole is left as it was. */
class WholeFileTest {
    private val dir = Files.createTempDirectory("whole-file").toFile()
    private val file = File(dir, "counts.json")

    @AfterTest fun clear() { dir.deleteRecursively() }

    @Test fun theTextReplacesWhatWasThere() {
        file.writeText("a longer text from before")
        file.replaceText("new")
        assertEquals("new", file.readText())
        assertEquals(listOf(file.name), dir.list()!!.toList(), "something was left beside it")
    }

    @Test fun aFileThatIsNotThereIsMade() {
        file.replaceText("new")
        assertEquals("new", file.readText())
    }

    @Test fun aWriteThatFailsLeavesTheOldText() {
        file.writeText("old")
        File(dir, "counts.json.tmp/in the way").mkdirs() // so the new text cannot be written
        assertFails { file.replaceText("new") }
        assertEquals("old", file.readText())
    }
}
