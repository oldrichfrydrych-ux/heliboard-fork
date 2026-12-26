// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.appprofile

import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.view.children
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.SnippetStore
import helium314.keyboard.expander.TriggerMode
import helium314.keyboard.expander.panel.SnippetsPanelView
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.InputAttributes
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.addPinnedKey
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.theming.perapp.AppThemes
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A profile on the real keyboard views, switching apps without building the views again.
 *
 * [enter] does what focusing a field does up to the point where the views would be rebuilt: load
 * the settings for the new app, refresh the strip, reload the keyboard.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowInputMethodService::class])
class AppProfileKeyboardTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val switcher = KeyboardSwitcher.getInstance()
    private val prefs = latinIME.prefs()
    private val root: View

    init {
        prefs.edit { clear() }
        AppThemes.rememberApp(null, latinIME.packageName)
        root = switcher.onCreateInputView(latinIME, true)
        switcher.reloadMainKeyboard()
    }

    @AfterTest fun tearDown() {
        AppThemes.rememberApp(null, latinIME.packageName)
        ShadowInputMethodService.currentPackageName = null
        prefs.edit { clear() }
    }

    private val strip get() = root.findViewById<SuggestionStripView>(R.id.suggestion_strip_view)
    private val pinned get() = root.findViewById<ViewGroup>(R.id.pinned_keys).children.map { it.tag }.toList()

    private fun enter(app: String) {
        ShadowInputMethodService.currentPackageName = app
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; packageName = app }
        Settings.getInstance().loadSettings(latinIME, Locale.ENGLISH, InputAttributes(info, false, latinIME.packageName))
        strip.updatePinnedKeys()
        switcher.reloadMainKeyboard()
    }

    @Test fun `the keyboard changes its height with the app`() {
        prefs.edit { putInt(AppProfile.PREF_HEIGHT_PREFIX + "mail", 80) }
        enter("chat")
        val usual = switcher.keyboard!!.mId.height
        val view = switcher.mainKeyboardView
        enter("mail")
        assertEquals(usual * 0.8f, switcher.keyboard!!.mId.height.toFloat(), 2f)
        enter("chat")
        assertEquals(usual, switcher.keyboard!!.mId.height)
        assertSame(view, switcher.mainKeyboardView)
    }

    @Test fun `the pinned keys change with the app`() {
        addPinnedKey(prefs, ToolbarKey.UNDO)
        prefs.edit { putString(AppProfile.PREF_PINNED_PREFIX + "mail", "COPY:true|PASTE:true") }
        enter("chat")
        assertEquals(listOf<Any?>(ToolbarKey.UNDO), pinned)
        enter("mail")
        assertEquals(listOf<Any?>(ToolbarKey.COPY, ToolbarKey.PASTE), pinned)
        enter("chat")
        assertEquals(listOf<Any?>(ToolbarKey.UNDO), pinned)
    }

    /** The point of not rebuilding: two apps with the same keys keep the very same buttons. */
    @Test fun `the same pinned keys keep their buttons`() {
        addPinnedKey(prefs, ToolbarKey.UNDO)
        enter("chat")
        val button = root.findViewById<ViewGroup>(R.id.pinned_keys).getChildAt(0)
        enter("notes")
        assertSame(button, root.findViewById<ViewGroup>(R.id.pinned_keys).getChildAt(0))
    }

    // the snippets panel

    private fun View.findPanel(): SnippetsPanelView? = when (this) {
        is SnippetsPanelView -> this
        is ViewGroup -> children.firstNotNullOfOrNull { it.findPanel() }
        else -> null
    }

    private val chips get() = assertNotNull(switcher.wrapperView?.findPanel())
        .findViewById<LinearLayout>(R.id.snippets_folders).children.map { it as TextView }.toList()

    private fun chosenFolder() = chips.single { it.alpha == 1f }.text.toString()
    private fun tapFolder(name: String) = assertTrue(chips.single { it.text.toString() == name }.performClick())

    private fun openPanelIn(app: String) {
        enter(app)
        switcher.setSnippetsKeyboard()
    }

    private fun closePanel() = switcher.resetKeyboardStateToAlphabet()

    private fun snippets(vararg folders: String) = folders.forEachIndexed { i, folder ->
        SnippetStore.upsert(latinIME, null, Snippet(";$i", "text", TriggerMode.ON_DELIMITER, folder = folder))
    }

    @Test fun `the panel opens on the app's folder every time`() {
        snippets("Doma", "Práce")
        prefs.edit { putString(AppProfile.PREF_FOLDER_PREFIX + "mail", "Práce") }
        openPanelIn("mail")
        assertEquals("Práce", chosenFolder())
        tapFolder("Doma")
        assertEquals("Doma", chosenFolder())
        closePanel()
        openPanelIn("mail")
        assertEquals("Práce", chosenFolder())
    }

    @Test fun `elsewhere the panel keeps the tapped folder across a visit to that app`() {
        snippets("Doma", "Práce")
        prefs.edit { putString(AppProfile.PREF_FOLDER_PREFIX + "mail", "Práce") }
        openPanelIn("chat")
        tapFolder("Doma")
        closePanel()
        openPanelIn("mail")
        assertEquals("Práce", chosenFolder())
        closePanel()
        openPanelIn("chat")
        assertEquals("Doma", chosenFolder())
    }

    @Test fun `a folder that is gone means all of them`() {
        snippets("Doma")
        prefs.edit { putString(AppProfile.PREF_FOLDER_PREFIX + "mail", "Práce") }
        openPanelIn("mail")
        assertEquals(latinIME.getString(R.string.snippets_panel_folder_all), chosenFolder())
    }
}
