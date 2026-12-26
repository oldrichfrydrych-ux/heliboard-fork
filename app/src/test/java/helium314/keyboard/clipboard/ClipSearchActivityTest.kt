// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.keyboard.clipboard.ClipboardAdapter
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.database.ClipboardDao
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ClipSearchActivityTest {

    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val dao = ClipboardDao.getInstance(latinIME)!!
    private lateinit var window: ClipSearchActivity
    private val field get() = window.findViewById<EditText>(R.id.clip_search_query)
    private val rows get() = window.findViewById<RecyclerView>(R.id.clip_search_list).adapter as ClipboardAdapter

    @BeforeTest fun open() {
        dao.listener = null
        dao.clear()
        // newest first in the list: kůň, faktura, kun
        listOf("kun", "faktura", "kůň").forEachIndexed { i, text -> dao.addClip(1000L + i, false, text) }
        ClipSearchActivity.open(latinIME)
        window = Robolectric.buildActivity(ClipSearchActivity::class.java).setup().get()
    }

    private fun shown() = rows.shownEntries!!.map { it.text }
    private fun idOf(text: String) = dao.getAll().first { it.text == text }.id

    @Test fun `deleting in the narrowed list removes that clip for good`() {
        field.setText("kun")
        assertEquals(listOf<String?>("kůň", "kun"), shown())
        rows.removeEntry(idOf("kun"))
        assertEquals(listOf<String?>("kůň"), shown())
        assertEquals(listOf<String?>("kůň", "faktura"), dao.getAll().map { it.text })
        field.setText("")
        assertEquals(listOf<String?>("kůň", "faktura"), shown())
    }

    @Test fun `the query is not to be learned`() =
        assertTrue(field.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
}
