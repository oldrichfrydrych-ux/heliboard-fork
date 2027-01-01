// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.panel

import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.expander.form.FormTrigger
import helium314.keyboard.expander.form.SnippetFormController
import helium314.keyboard.expander.form.SnippetFormView
import helium314.keyboard.expander.panel.SnippetsPanelView
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.clipboard.ClipboardHistoryView
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.toolbar.MorePanelView
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What a screen reader finds out about the panels, and that nothing in them needs a swipe. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(shadows = [ShadowInputMethodManager2::class, ShadowInputMethodService::class], qualifiers = "w411dp-h891dp-xxhdpi")
class SpokenTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val switcher = KeyboardSwitcher.getInstance()
    private val dao = ClipboardDao.getInstance(latinIME)!!

    init {
        ShadowInputMethodService.reset()
        dao.listener = null
        dao.clear()
        dao.addClip(System.currentTimeMillis() - 600_000, false, "a clip")
        SnippetStore.upsert(latinIME, null, Snippet(";s", "text", name = "Greeting"))
        latinIME.setInputView(latinIME.onCreateInputView())
        switcher.reloadMainKeyboard()
    }

    @AfterTest fun clear() {
        SnippetFormController.cancel()
        switcher.resetKeyboardStateToAlphabet()
        dao.clear()
        ShadowInputMethodService.reset()
        latinIME.prefs().edit { clear() }
    }

    @Test fun `a clip can be deleted and pinned without a gesture`() {
        val row = openClipboard()
        assertEquals(string(android.R.string.paste), row.label(AccessibilityNodeInfoCompat.ACTION_CLICK))
        assertEquals(string(R.string.tactus_spoken_pin), row.label(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK))
        val delete = assertNotNull(row.info().actionList.firstOrNull { it.label == string(R.string.delete) }, "${row.info().actionList}")
        assertTrue(row.performAccessibilityAction(delete.id, null))
        assertEquals(0, dao.count())
    }

    @Test fun `a pinned clip offers to be unpinned`() {
        dao.clear()
        dao.addClip(System.currentTimeMillis(), true, "pinned")
        assertEquals(string(R.string.tactus_spoken_unpin), openClipboard().label(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK))
    }

    @Test fun `the keys behind more are buttons that say what holding does and whether they are on`() {
        latinIME.prefs().edit { putBoolean(Settings.PREF_ALWAYS_INCOGNITO_MODE, true) }
        switcher.stripContainer!!.findViewById<ViewGroup>(R.id.toolbar).children.last().performClick()
        val cells = all(view<MorePanelView>())
            .filter { it.tag is ToolbarKey && it.hasOnClickListeners() }.toList()
        val incognito = cells.first { it.tag == ToolbarKey.INCOGNITO }
        assertEquals(string(R.string.tactus_spoken_move), incognito.label(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK))
        assertEquals(Button::class.java.name, incognito.info().className)
        assertTrue(incognito.info().isCheckable && incognito.isOn())
        assertFalse(cells.first { it.tag == ToolbarKey.COPY }.info().isCheckable, "copying is not on or off")
    }

    @Test fun `every panel says its name when it opens`() {
        openClipboard()
        assertEquals(string(R.string.clipboard), ViewCompat.getAccessibilityPaneTitle(view<ClipboardHistoryView>()))
        switcher.setSnippetsKeyboard()
        assertEquals(string(R.string.snippets), ViewCompat.getAccessibilityPaneTitle(view<SnippetsPanelView>()))
        switcher.stripContainer!!.findViewById<ViewGroup>(R.id.toolbar).children.last().performClick()
        assertEquals(string(R.string.tactus_more), ViewCompat.getAccessibilityPaneTitle(view<MorePanelView>()))
    }

    @Test fun `the pencil says which snippet it opens`() {
        switcher.setSnippetsKeyboard()
        val panel = view<SnippetsPanelView>().laidOut()
        assertTrue(all(panel).any { it.contentDescription == latinIME.getString(R.string.tactus_spoken_edit, "Greeting") })
        val row = panel.findViewById<RecyclerView>(R.id.snippets_list).getChildAt(0)
        assertEquals(string(R.string.tactus_insert_confirm), row.label(AccessibilityNodeInfoCompat.ACTION_CLICK))
    }

    @Test fun `a new question is read out once, and an empty choice has a name`() {
        SnippetFormController.open("{input:Name} {choice:|yes}", 0, 0, FormTrigger("", "", "", false))
        val row = SnippetFormView.create(latinIME, switcher.stripContainer!!)!!
        val question = all(row).first { (it as? TextView)?.text?.toString() == "Name" } as TextView
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, question.accessibilityLiveRegion)
        var said = 0
        question.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { said++ }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        SnippetFormController.onCodePoint('x'.code)
        assertEquals(0, said, "every letter would read the question again")
        SnippetFormController.next()
        assertEquals(1, said)
        assertTrue(all(row).any { it.contentDescription == string(R.string.tactus_spoken_leave_out) })
    }

    @Test fun `one swipe leads from key to key`() {
        shadowOf(latinIME.getSystemService(AccessibilityManager::class.java)).run { setEnabled(true); setTouchExplorationEnabled(true) }
        // the system learns where the focus is only from what comes up through the parents
        val focused = mutableListOf<Int>()
        object : FrameLayout(latinIME) {
            override fun requestSendAccessibilityEvent(child: View, event: AccessibilityEvent): Boolean {
                focused += event.eventType
                return true
            }
        }.addView(switcher.wrapperView!!.also { (it.parent as? ViewGroup)?.removeView(it) })
        val keys = switcher.mainKeyboardView!!
        keys.setKeyboard(keys.keyboard!!)
        val nodes = assertNotNull(keys.accessibilityNodeProvider)
        assertFalse(nodes.createAccessibilityNodeInfo(1)!!.isAccessibilityFocused)
        focused.clear()
        assertTrue(nodes.performAction(1, AccessibilityNodeInfoCompat.ACTION_ACCESSIBILITY_FOCUS, null))
        assertTrue(nodes.createAccessibilityNodeInfo(1)!!.isAccessibilityFocused)
        assertEquals(listOf(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED), focused)
    }

    @Test fun `a key behind more has a name even when its label is scrolled out of view`() {
        switcher.stripContainer!!.findViewById<ViewGroup>(R.id.toolbar).children.last().performClick()
        val copy = all(view<MorePanelView>()).first { it.tag == ToolbarKey.COPY && it.hasOnClickListeners() }
        assertEquals(string(MorePanelView.shortName(ToolbarKey.COPY)), copy.contentDescription)
    }

    @Test fun `the arrow of the toolbar says whether the toolbar is open`() {
        val arrow = switcher.stripContainer!!.findViewById<View>(R.id.suggestions_strip_toolbar_key)
        val toolbar = switcher.stripContainer!!.findViewById<View>(R.id.toolbar_container)
        toolbar.visibility = View.GONE
        assertEquals(listOf(AccessibilityNodeInfoCompat.ACTION_EXPAND), arrow.expandOrCollapse())
        assertTrue(arrow.performAccessibilityAction(AccessibilityNodeInfoCompat.ACTION_EXPAND, null))
        assertEquals(View.VISIBLE, toolbar.visibility)
        assertEquals(listOf(AccessibilityNodeInfoCompat.ACTION_COLLAPSE), arrow.expandOrCollapse())
    }

    @Test fun `an empty list of snippets is not a stop of its own`() {
        latinIME.prefs().edit { clear() }
        switcher.setSnippetsKeyboard()
        assertEquals(View.INVISIBLE, view<SnippetsPanelView>().findViewById<View>(R.id.snippets_list).visibility)
    }

    private fun View.expandOrCollapse() = info().actionList.map { it.id }
        .filter { it == AccessibilityNodeInfoCompat.ACTION_EXPAND || it == AccessibilityNodeInfoCompat.ACTION_COLLAPSE }

    private fun openClipboard(): View {
        switcher.setClipboardKeyboard()
        return view<ClipboardHistoryView>().laidOut().findViewById<RecyclerView>(R.id.clipboard_list).getChildAt(0)
    }

    private fun <T : View> T.laidOut() = apply {
        measure(0, 0)
        layout(0, 0, measuredWidth, measuredHeight)
    }

    private inline fun <reified T : View> view(): T = all(switcher.wrapperView!!).filterIsInstance<T>().first()
    private fun string(id: Int) = latinIME.getString(id)
    private fun View.info() = AccessibilityNodeInfoCompat.wrap(createAccessibilityNodeInfo())
    private fun View.label(action: Int) = info().actionList.lastOrNull { it.id == action }?.label?.toString()

    @Suppress("DEPRECATION")
    private fun View.isOn() = info().isChecked

    private fun all(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (child in view.children) yieldAll(all(child))
    }
}
