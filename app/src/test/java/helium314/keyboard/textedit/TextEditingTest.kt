// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.Html
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.event.Event
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.ShadowKeyboardSwitcher
import helium314.keyboard.latin.common.Constants
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The edits and their undo, on a text field. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ShadowKeyboardSwitcher::class,
])
class TextEditingTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val logic get() = latinIME.inputLogic
    private val text get() = ShadowInputMethodService.text
    private val selected get() = ShadowInputMethodService.selectedText

    @BeforeTest fun setUp() {
        ShadowInputMethodService.reset()
        TextEditing.onFieldGone()
    }

    @AfterTest fun tearDown() {
        ShadowInputMethodService.reset()
        TextEditing.onFieldGone()
    }

    private fun field(content: String, select: String = "") {
        ShadowInputMethodService.text = content
        val start = if (select.isEmpty()) content.length else content.indexOf(select)
        select(start, start + select.length)
    }

    private fun select(start: Int, end: Int) {
        ShadowInputMethodService.selectionStart = start
        ShadowInputMethodService.selectionEnd = end
        logic.mConnection.resetCachesUponCursorMoveAndReturnSuccess(start, end, false)
    }

    private fun press(code: Int) = latinIME.onEvent(Event.createSoftwareKeypressEvent(
        Event.NOT_A_CODE_POINT, code, 0, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false))

    @Test fun `only the selection changes, and it stays selected`() {
        field("Můj kůň běží", "kůň")
        logic.editSelectedText(::withoutAccents)
        assertEquals("Můj kun běží", text)
        assertEquals("kun", selected)
    }

    @Test fun `with nothing selected nothing changes`() {
        field("Můj  kůň")
        logic.editSelectedText(::withoutAccents)
        logic.editSelectedText(::withTidySpaces)
        logic.editSelectedText(null)
        assertEquals("Můj  kůň", text)
        assertFalse(TextEditing.canUndo)
    }

    @Test fun `an edit that changes nothing leaves nothing to undo`() {
        field("kun", "kun")
        logic.editSelectedText(::withoutAccents)
        assertFalse(TextEditing.canUndo)
    }

    @Test fun `the undo key takes back one edit at a time`() {
        field("a kůň  běží", "kůň  běží")
        logic.editSelectedText(::withoutAccents)
        logic.editSelectedText(::withTidySpaces)
        assertEquals("a kun bezi", text)
        press(KeyCode.UNDO)
        assertEquals("a kun  bezi", text)
        press(KeyCode.UNDO)
        assertEquals("a kůň  běží", text)
        assertEquals("kůň  běží", selected)
    }

    @Test fun `an edit is undone also after the selection is gone`() {
        field("a kůň b", "kůň")
        logic.editSelectedText(::withoutAccents)
        select(1, 1)
        press(KeyCode.UNDO)
        assertEquals("a kůň b", text)
    }

    @Test fun `a change of case is undone too`() {
        field("a kůň b", "kůň")
        logic.editSelectedText(null)
        assertTrue(text != "a kůň b")
        press(KeyCode.UNDO)
        assertEquals("a kůň b", text)
    }

    @Test fun `a change of case after another edit starts from the edited text`() {
        field("a kůň b", "kůň")
        logic.editSelectedText(null)
        logic.editSelectedText(::withoutAccents)
        logic.editSelectedText(null)
        assertEquals("kun", selected.lowercase())
    }

    @Test fun `typing closes the row and forgets the edits`() {
        field("a kůň b", "kůň")
        press(KeyCode.EDIT_TEXT)
        assertTrue(TextEditing.isOpen)
        logic.editSelectedText(::withoutAccents)
        select(7, 7)
        latinIME.onEvent(Event.createEventForCodePointFromUnknownSource('x'.code))
        assertFalse(TextEditing.isOpen)
        assertFalse(TextEditing.canUndo)
    }

    @Test fun `moving the cursor keeps the row open`() {
        press(KeyCode.EDIT_TEXT)
        press(KeyCode.ARROW_LEFT)
        assertTrue(TextEditing.isOpen)
    }

    @Test fun `looking behind More does not cost the undo`() {
        field("a kůň b", "kůň")
        logic.editSelectedText(::withoutAccents)
        press(KeyCode.TOOLBAR_MORE)
        assertTrue(TextEditing.canUndo)
    }

    @Test fun `pasting leaves the formatting behind`() {
        val clipboard = latinIME.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newHtmlText("", Html.fromHtml("<b>tučně</b>", 0), "<b>tučně</b>"))
        val pasted: CharSequence? = latinIME.clipboardHistoryManager.getPrimaryClipIfText()
        assertTrue(pasted is String, "a String cannot carry formatting")
        assertEquals("tučně", pasted)
    }
}
