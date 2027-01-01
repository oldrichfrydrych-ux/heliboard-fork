// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.panel

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsRequest
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The snippets panel: four rows at once, the pencil, and what is in the strip above it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // rows have to have a real height
@Config(shadows = [ShadowInputMethodManager2::class, ShadowInputMethodService::class], qualifiers = "w411dp-h891dp-xxhdpi")
class SnippetsPanelRowsTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val switcher = KeyboardSwitcher.getInstance()

    init {
        ShadowInputMethodService.reset()
        for (i in 1..6) SnippetStore.upsert(latinIME, null,
            Snippet(";s$i", "text number $i", name = "Name $i", folder = if (i < 3) "Work" else ""))
        latinIME.setInputView(latinIME.onCreateInputView())
        switcher.reloadMainKeyboard()
    }

    @AfterTest fun clear() {
        switcher.resetKeyboardStateToAlphabet()
        ShadowInputMethodService.reset()
        SettingsRequest.take()
        latinIME.prefs().edit { clear() }
    }

    private val panel get() = all(switcher.wrapperView!!).filterIsInstance<SnippetsPanelView>().first()
    private val list get() = panel.findViewById<RecyclerView>(R.id.snippets_list)
    private val header get() = switcher.stripContainer!!.findViewById<View>(R.id.panel_header)
    private val filter get() = panel.findViewById<View>(R.id.snippets_header)

    private fun open(typed: String = "") {
        ShadowInputMethodService.text = typed
        ShadowInputMethodService.selectionStart = typed.length
        ShadowInputMethodService.selectionEnd = typed.length
        latinIME.inputLogic.mConnection.resetCachesUponCursorMoveAndReturnSuccess(typed.length, typed.length, false)
        switcher.setSnippetsKeyboard()
        panel.measure(0, 0) // it knows its size itself
        panel.layout(0, 0, panel.measuredWidth, panel.measuredHeight)
    }

    @Test fun `four snippets are seen at once`() {
        open()
        val whole = list.children.count { it.top >= 0 && it.bottom <= list.height }
        assertTrue(whole >= 4, "$whole rows of ${list.getChildAt(0)?.height} px fit into ${list.height} px")
    }

    @Test fun `the pencil opens that snippet and nothing is inserted`() {
        open()
        val pencil = all(list).first { it.contentDescription == latinIME.getString(R.string.tactus_spoken_edit, "Name 1") }
        val dp = latinIME.resources.displayMetrics.density
        assertTrue(pencil.width >= 48 * dp && pencil.height >= 48 * dp, "${pencil.width / dp} x ${pencil.height / dp} dp")
        pencil.performClick()
        assertEquals(SettingsRequest.EditSnippet(";s1"), SettingsRequest.take())
        assertEquals("", ShadowInputMethodService.text)
    }

    @Test fun `the strip has the way back, the folders and a new snippet`() {
        open()
        val words = all(header).filterIsInstance<TextView>().map { it.text.toString() }.toList()
        assertEquals(listOf(latinIME.getString(R.string.snippets_panel_folder_all), "Work"), words)
        all(header).first { (it as? TextView)?.text == "Work" }.performClick()
        assertEquals(2, list.adapter!!.itemCount)
        all(header).first { it.contentDescription == latinIME.getString(R.string.expander_add_snippet) }.performClick()
        assertEquals(SettingsRequest.NewSnippet(""), SettingsRequest.take())
    }

    @Test fun `the arrow closes the panel`() {
        open()
        all(header).first { it.contentDescription == latinIME.getString(R.string.tactus_panel_back) }.performClick()
        assertFalse(panel.isVisible)
        assertEquals(null, header)
    }

    @Test fun `what is typed narrows the list until the line above it is tapped`() {
        open("number 3")
        open("3")
        assertEquals(1, list.adapter!!.itemCount)
        assertTrue(assertNotNull(filter).isVisible)
        filter.performClick()
        assertEquals(6, list.adapter!!.itemCount)
        assertFalse(filter.isVisible)
    }

    @Test fun `a word that finds nothing does not empty the list, and stays in the text`() {
        open("ahoj")
        assertEquals(6, list.adapter!!.itemCount)
        assertFalse(filter.isVisible)
        latinIME.insertSnippet(SnippetStore.getAll(latinIME).first())
        assertTrue(ShadowInputMethodService.text.startsWith("ahoj"), ShadowInputMethodService.text)
    }

    private fun all(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (child in view.children) yieldAll(all(child))
    }
}
