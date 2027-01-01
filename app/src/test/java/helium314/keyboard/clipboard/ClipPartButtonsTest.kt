// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import kotlin.test.assertTrue
import helium314.keyboard.latin.utils.dpToPx
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.keyboard.clipboard.ClipboardAdapter
import helium314.keyboard.keyboard.clipboard.ClipboardLayoutParams
import helium314.keyboard.keyboard.clipboard.OnKeyEventListener
import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.database.ClipboardDao
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@RunWith(RobolectricTestRunner::class)
class ClipPartButtonsTest : OnKeyEventListener {

    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val dao = ClipboardDao.getInstance(latinIME)!!.apply { listener = null }
    private val pasted = mutableListOf<String>()
    private val adapter = ClipboardAdapter(ClipboardLayoutParams(latinIME), this).apply { offersParts = true }
    private val row = adapter.onCreateViewHolder(
        RecyclerView(latinIME).apply { layoutManager = LinearLayoutManager(latinIME) }, 0)
    private val parts = row.itemView.findViewById<ViewGroup>(R.id.clipboard_entry_parts)

    override fun onKeyDown(clipId: Long) = Unit
    override fun onKeyUp(clipId: Long) { pasted += "whole clip" }
    override fun onSnippetFromClip(clipId: Long) = Unit
    override fun onPartPicked(part: String) { pasted += part }

    private fun entry(text: String): ClipboardHistoryEntry {
        dao.clear()
        dao.addClip(1000L, false, text)
        return dao.getAll().single()
    }

    private fun labels() = parts.children.filter { it.isVisible }.map { (it as TextView).text.toString() }.toList()

    @Test fun `a tap on a part pastes the part and not the clip`() {
        row.setContent(entry("Kód 4821, viz www.example.cz"))
        assertEquals(listOf("4821", "www.example.cz"), labels())
        parts.children.last().performClick()
        assertEquals(listOf("www.example.cz"), pasted)
    }

    @Test fun `a recycled row shows only the parts of its new clip`() {
        row.setContent(entry("Kód 4821, viz www.example.cz"))
        row.setContent(entry("Kód 7391"))
        assertEquals(listOf("7391"), labels())
        parts.children.first().performClick()
        assertEquals(listOf("7391"), pasted)
        row.setContent(entry("nic"))
        assertFalse(parts.isVisible)
    }

    @Test fun `a short part is still as large as a finger`() {
        row.setContent(entry("Kód 7391"))
        val any = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        val button = parts.children.first().apply { measure(any, any) }
        val finger = 48.dpToPx(latinIME.resources)
        assertTrue(button.measuredWidth >= finger, "${button.measuredWidth} wide")
        assertTrue(button.measuredHeight >= finger, "${button.measuredHeight} high")
    }

    @Test fun `a list that offers no parts shows none`() {
        adapter.offersParts = false
        row.setContent(entry("Kód 4821"))
        assertFalse(parts.isVisible)
    }
}
