// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.toolbar

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.view.children
import androidx.core.view.isVisible
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.getEnabledToolbarKeys
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The toolbar's six keys, and the panel with the others. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodManager2::class, ShadowInputMethodService::class])
class MorePanelTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val switcher = KeyboardSwitcher.getInstance()
    private val prefs = latinIME.prefs()

    init {
        latinIME.setInputView(latinIME.onCreateInputView())
        switcher.reloadMainKeyboard()
    }

    @AfterTest fun clear() = prefs.edit { clear() }

    private val toolbar get() = switcher.stripContainer!!.findViewById<ViewGroup>(R.id.toolbar)
    private val more get() = toolbar.children.last()
    private val panel get() = all(switcher.wrapperView!!).filterIsInstance<MorePanelView>().firstOrNull()
    private val header get() = switcher.stripContainer!!.findViewById<View>(R.id.panel_header)

    @Test fun `six keys and more stand on the toolbar`() {
        assertEquals(7, toolbar.childCount)
        assertEquals(ToolbarPlaces.onStrip(getEnabledToolbarKeys(prefs)), toolbar.children.take(6).map { it.tag }.toList())
        assertEquals(latinIME.getString(R.string.tactus_more), more.contentDescription)
    }

    @Test fun `more opens over the keyboard and its arrow closes it`() {
        more.performClick()
        assertTrue(assertNotNull(panel).isVisible)
        assertTrue(all(header).filterIsInstance<TextView>().any { it.text == latinIME.getString(R.string.tactus_more) })

        described(R.string.tactus_panel_back).performClick()
        assertFalse(panel!!.isVisible)
        assertNull(header, "the header stayed over the suggestions")
        assertTrue(switcher.mainKeyboardView!!.isVisible)
    }

    @Test fun `every key has its name under it`() {
        more.performClick()
        val cells = cells()
        assertEquals(ToolbarPlaces.behindMore(prefs.getString(Settings.PREF_TOOLBAR_KEYS, helium314.keyboard.latin.utils.defaultToolbarPref)!!) - ToolbarKey.VOICE,
            cells.map { it.tag } - ToolbarKey.VOICE)
        assertTrue(cells.all { cell -> all(cell).filterIsInstance<TextView>().any { it.text.isNotBlank() } })
    }

    @Test fun `a key that is tapped closes the panel unless it is one to tap again`() {
        more.performClick()
        cells().first { it.tag == ToolbarKey.LEFT }.performClick()
        assertTrue(panel!!.isVisible, "an arrow is tapped more than once")
        cells().first { it.tag == ToolbarKey.COPY }.performClick()
        assertFalse(panel!!.isVisible)
    }

    @Test fun `holding a key moves it to the toolbar`() {
        val last = toolbar.getChildAt(5).tag
        more.performClick()
        cells().first { it.tag == ToolbarKey.REDO }.performLongClick()
        assertEquals(ToolbarKey.REDO, toolbar.getChildAt(5).tag)
        assertEquals(7, toolbar.childCount)
        assertEquals(last, cells().first().tag, "the key that had to go is the first one behind more")
        assertFalse(cells().any { it.tag == ToolbarKey.REDO })
    }

    private fun cells() = all(panel!!).filter { it.tag is ToolbarKey && it.hasOnClickListeners() }.toList()
    private fun described(id: Int) = all(header).first { it.contentDescription == latinIME.getString(id) }

    private fun all(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (child in view.children) yieldAll(all(child))
    }
}
