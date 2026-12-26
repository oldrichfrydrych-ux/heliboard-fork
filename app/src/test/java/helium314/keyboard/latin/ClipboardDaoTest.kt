// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import androidx.core.content.edit
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Clips are addressed by id: a position is only right until the list changes or is filtered. */
@RunWith(RobolectricTestRunner::class)
class ClipboardDaoTest {

    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val manager = latinIME.clipboardHistoryManager
    private val dao = ClipboardDao.getInstance(latinIME)!!
    private val texts get() = dao.getAll().map { it.text }

    @BeforeTest fun fill() {
        dao.listener = null
        dao.clear()
        // newest first in the list: c, b, a
        listOf("a", "b", "c").forEachIndexed { i, text -> dao.addClip(1000L + i, false, text) }
    }

    @AfterTest fun reset() {
        dao.listener = null
        pinnedFirst(true)
    }

    private fun idOf(text: String) = dao.getAll().first { it.text == text }.id

    private fun pinnedFirst(value: Boolean) {
        latinIME.prefs().edit { putBoolean(Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST, value) }
        latinIME.mSettings.onSharedPreferenceChanged(latinIME.prefs(), Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST)
        dao.sort()
    }

    @Test fun `removing hits the clip asked for after the list has moved on`() {
        val b = idOf("b")
        dao.addClip(5000L, false, "d") // everything is one position further now
        assertTrue(manager.removeEntry(b))
        assertEquals(listOf<String?>("d", "c", "a"), texts)
    }

    @Test fun `a pinned clip is not removed`() {
        val b = idOf("b")
        manager.toggleClipPinned(b)
        assertFalse(manager.canRemove(b))
        assertFalse(manager.removeEntry(b))
        assertEquals(3, texts.size)
    }

    @Test fun `a clip that is gone is answered, not thrown`() {
        val b = idOf("b")
        manager.removeEntry(b)
        assertNull(manager.getHistoryEntryContent(b))
        assertFalse(manager.canRemove(b))
        assertFalse(manager.removeEntry(b))
        manager.toggleClipPinned(b)
        assertEquals(listOf<String?>("c", "a"), texts)
    }

    /** Replays what the list is told and compares it with what is stored. */
    @Test fun `clearing reports the rows that went, with a pinned clip in the middle`() {
        pinnedFirst(false)
        val b = dao.getAll().first { it.text == "b" }
        b.isPinned = true
        val shown = texts.toMutableList()
        assertEquals("b", shown[1])
        dao.listener = object : ClipboardDao.Listener {
            override fun onClipInserted(position: Int) = Unit
            override fun onClipMoved(oldPosition: Int, newPosition: Int) = Unit
            override fun onClipsRemoved(position: Int, count: Int) = repeat(count) { shown.removeAt(position) }
        }
        dao.clearNonPinned()
        assertEquals(listOf<String?>("b"), texts)
        assertEquals(texts, shown)
    }

    @Test fun `clearing everything reports every row`() {
        var removed = 0
        dao.listener = object : ClipboardDao.Listener {
            override fun onClipInserted(position: Int) = Unit
            override fun onClipMoved(oldPosition: Int, newPosition: Int) = Unit
            override fun onClipsRemoved(position: Int, count: Int) { removed += count }
        }
        dao.clear()
        assertEquals(3, removed)
    }
}
