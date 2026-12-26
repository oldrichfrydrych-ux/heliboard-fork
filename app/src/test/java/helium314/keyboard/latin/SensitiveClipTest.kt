// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import helium314.keyboard.latin.database.ClipboardDao
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What the clipboard history keeps, seen from the system clipboard rather than from the DAO.
 *
 * A password manager marks what it copies as sensitive. The suggestion strip already honoured that
 * by drawing asterisks, while the history stored the same text in the clear, so the password was
 * one tap on the clipboard key away.
 */
@RunWith(RobolectricTestRunner::class)
class SensitiveClipTest {

    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val clipboard = latinIME.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val history get() = ClipboardDao.getInstance(latinIME)!!.getAll().map { it.text }

    @BeforeTest fun emptyHistory() = ClipboardDao.getInstance(latinIME)!!.clear()

    private fun copy(text: String, sensitive: Boolean?) {
        val clip = ClipData.newPlainText("", text)
        // The literal key, because apps set it on versions older than the constant.
        if (sensitive != null) clip.description.extras =
            PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", sensitive) }
        clipboard.setPrimaryClip(clip)
        latinIME.clipboardHistoryManager.onPrimaryClipChanged()
    }

    @Test fun `ordinary text is kept`() {
        copy("ordinary", sensitive = null)
        assertEquals(listOf<String?>("ordinary"), history)
    }

    @Test fun `text marked as not sensitive is kept`() {
        copy("explicitly ordinary", sensitive = false)
        assertEquals(listOf<String?>("explicitly ordinary"), history)
    }

    @Test fun `text marked as sensitive is not kept`() {
        copy("hunter2", sensitive = true)
        assertEquals(emptyList(), history)
    }

    /** The strip pastes from the system clipboard, so skipping the history must leave that alone. */
    @Test fun `sensitive text can still be pasted`() {
        copy("hunter2", sensitive = true)
        assertEquals("hunter2", latinIME.clipboardHistoryManager.getPrimaryClipIfText())
    }
}
