// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.database.ClipboardDao
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What was removed from the clipboard can be put back for as long as somebody offers it. */
@RunWith(RobolectricTestRunner::class)
class RemovedClipsTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val dao = ClipboardDao.getInstance(latinIME)!!
    private val texts get() = dao.getAll().map { it.text }
    private var offered = 0

    @BeforeTest fun fill() {
        dao.listener = null
        dao.clear()
        listOf("a", "b", "c").forEachIndexed { i, text -> dao.addClip(1000L + i, false, text) }
        RemovedClips.onHeld = { offered = it }
    }

    @AfterTest fun reset() {
        RemovedClips.onHeld = null
        RemovedClips.forget()
        dao.clear()
    }

    private fun idOf(text: String) = dao.getAll().first { it.text == text }.id

    @Test fun `one clip comes back where it was`() {
        dao.deleteClip(idOf("b"))
        assertEquals(1, offered)
        assertEquals(listOf<String?>("c", "a"), texts)
        RemovedClips.putBack()
        assertEquals(listOf<String?>("c", "b", "a"), texts)
        assertEquals(1001L, dao.getAll()[1].timeStamp)
    }

    @Test fun `clearing everything can be taken back too`() {
        dao.togglePinned(idOf("a"))
        dao.clearNonPinned()
        assertEquals(2, offered)
        RemovedClips.putBack()
        assertEquals(setOf<String?>("a", "b", "c"), texts.toSet())
        assertTrue(dao.getAll().first { it.text == "a" }.isPinned)
    }

    @Test fun `only the last removal is held`() {
        dao.deleteClip(idOf("a"))
        dao.deleteClip(idOf("b"))
        RemovedClips.putBack()
        RemovedClips.putBack()
        assertEquals(listOf<String?>("c", "b"), texts)
    }

    @Test fun `what was copied again in the meantime is not there twice`() {
        dao.deleteClip(idOf("b"))
        dao.addClip(9000L, false, "b")
        RemovedClips.putBack()
        assertEquals(1, texts.count { it == "b" })
    }

    @Test fun `a picture keeps its file until it is forgotten`() {
        val file = picture("one.png")
        dao.deleteClip(dao.getAll().first { it.filename == "one.png" }.id)
        assertTrue(file.exists())
        RemovedClips.putBack()
        assertTrue(file.exists())
        assertTrue(dao.getAll().any { it.filename == "one.png" })

        dao.deleteClip(dao.getAll().first { it.filename == "one.png" }.id)
        RemovedClips.forget()
        assertFalse(file.exists())
        RemovedClips.putBack()
        assertFalse(dao.getAll().any { it.filename == "one.png" })
    }

    @Test fun `where nobody offers to put it back nothing is kept`() {
        RemovedClips.onHeld = null
        val file = picture("two.png")
        dao.deleteClip(dao.getAll().first { it.filename == "two.png" }.id)
        assertFalse(file.exists())
        RemovedClips.putBack()
        assertFalse(dao.getAll().any { it.filename == "two.png" })
    }

    private fun picture(name: String) = File(ClipboardDao.clipFilesDir, name).apply {
        parentFile!!.mkdirs()
        writeText("a picture")
        dao.insertNewEntry(500L, false, null, name, listOf("image/png"), null)
    }
}
