// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.clipboard.ClipboardAdapter
import helium314.keyboard.keyboard.clipboard.ClipboardHistoryView
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.InputAttributes
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The clipboard's strip, and the bar that puts back what was removed. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class, ShadowInputMethodService::class])
class ClipboardPanelTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val switcher = KeyboardSwitcher.getInstance()
    private val dao = ClipboardDao.getInstance(latinIME)!!

    init {
        dao.listener = null
        dao.clear()
        val now = System.currentTimeMillis()
        listOf("a", "b", "c").forEachIndexed { i, text -> dao.addClip(now - 600_000 + i, false, text) }
        latinIME.setInputView(latinIME.onCreateInputView())
        switcher.reloadMainKeyboard()
        switcher.setClipboardKeyboard()
    }

    @AfterTest fun clear() {
        switcher.resetKeyboardStateToAlphabet()
        dao.clear()
        latinIME.prefs().edit { clear() }
    }

    private val strip get() = switcher.clipboardStrip!!
    private val panel get() = all(switcher.wrapperView!!).filterIsInstance<ClipboardHistoryView>().first()
    private val rows get() = panel.findViewById<RecyclerView>(R.id.clipboard_list).adapter as ClipboardAdapter
    private val bar get() = panel.findViewById<View>(R.id.undo_bar)

    @Test fun `the strip has the way back, the title, clear and search`() {
        assertEquals(latinIME.getString(R.string.tactus_panel_back), strip.getChildAt(0).contentDescription)
        assertEquals(latinIME.getString(R.string.clipboard), (strip.getChildAt(1) as TextView).text)
        assertEquals(listOf(ToolbarKey.CLEAR_CLIPBOARD, ToolbarKey.SEARCH_CLIPBOARD), strip.children.mapNotNull { it.tag as? ToolbarKey }.toList())
        strip.getChildAt(0).performClick()
        assertFalse(panel.isVisible)
        assertTrue(switcher.mainKeyboardView!!.isVisible)
    }

    @Test fun `a removed clip can be put back`() {
        rows.removeEntry(dao.getAll().first { it.text == "b" }.id)
        assertEquals(2, dao.count())
        val undo = all(assertNotNull(bar)).filterIsInstance<TextView>().first { it.text == latinIME.getString(R.string.tactus_clip_put_back) }
        undo.performClick()
        assertEquals(listOf<String?>("c", "b", "a"), dao.getAll().map { it.text })
        assertNull(bar)
    }

    @Test fun `the bar goes away by itself, and with the panel`() {
        rows.removeEntry(dao.getAll().first().id)
        assertNotNull(bar)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        assertNull(bar)

        rows.removeEntry(dao.getAll().first().id)
        assertNotNull(bar)
        switcher.resetKeyboardStateToAlphabet()
        assertNull(bar)
        RemovedClips.putBack()
        assertEquals(1, dao.count(), "it was kept after the panel closed")
    }

    /** Everywhere else a hold is felt, so here it would seem not to have been long enough. */
    @Test fun `a clip that is pinned by holding it is felt`() {
        val felt = mutableListOf<Int>()
        val row = object : LinearLayout(latinIME) {
            override fun performHapticFeedback(feedbackConstant: Int, flags: Int) = felt.add(feedbackConstant)
        }
        View.inflate(row.context, R.layout.clipboard_entry_key, row)
        row.layoutParams = RecyclerView.LayoutParams(800, 100)
        rows.ViewHolder(row)
        row.tag = dao.getAll().first().id
        latinIME.prefs().edit(commit = true) { putBoolean(Settings.PREF_VIBRATE_ON, true) }
        Settings.getInstance().loadSettings(latinIME, Locale.ENGLISH, InputAttributes(EditorInfo(), false, latinIME.packageName))
        AudioAndHapticFeedbackManager.getInstance().onSettingsChanged(Settings.getValues())
        row.performLongClick()
        assertEquals(listOf(HapticFeedbackConstants.LONG_PRESS), felt)
        assertTrue(dao.getAll().any { it.isPinned })
    }

    private fun all(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (child in view.children) yieldAll(all(child))
    }
}
