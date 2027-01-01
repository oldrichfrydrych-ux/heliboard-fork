// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import helium314.keyboard.event.Event
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.isModifier
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.common.Constants
import kotlin.math.max
import kotlin.math.min

/** The row of text edits: whether it is open, what it does to the field, and taking that back (T8). */
object TextEditing {

    /** Longer selections are left alone, as the change of case has always done. */
    const val MOST_CHARS = Constants.MAX_CHARACTERS_FOR_RECAPITALIZATION

    /** How far to look for the start and the end of a sentence, each way. */
    private const val AROUND = 1000

    private val history = EditHistory()

    @JvmStatic var isOpen = false
        private set
    @JvmStatic val canUndo get() = history.canUndo

    @JvmStatic fun open() { isOpen = true }

    /** Closes the row. What was edited can still be taken back with the Undo key. */
    @JvmStatic fun close() { isOpen = false }

    /** The field is gone, and with it the text the edits belong to. */
    @JvmStatic fun onFieldGone() {
        close()
        history.forget()
    }

    /**
     * Closes the row when [event] writes something, and returns whether it did.
     *
     * The edits are forgotten too: from here on Undo has to mean what was typed last.
     */
    @JvmStatic fun onKey(event: Event): Boolean =
        (event.codePoint > 0 || !(event.keyCode.isModifier() || event.keyCode in LEAVES_TEXT_ALONE)) && onTyped()

    /** The same for text that arrives without a key: an emoji, a clip, a swiped word. */
    @JvmStatic fun onTyped(): Boolean {
        history.forget()
        return isOpen.also { close() }
    }

    /** Selects what [unit] finds around the cursor, and returns whether there was anything. */
    @JvmStatic fun select(connection: RichInputConnection, unit: (String, Int) -> IntRange?): Boolean {
        val cursor = connection.expectedSelectionEnd
        val before = connection.getTextBeforeCursor(AROUND, 0)?.toString() ?: return false
        val after = connection.getTextAfterCursor(AROUND, 0)?.toString().orEmpty()
        val found = unit(before + after, before.length) ?: return false
        if (cursor < before.length) return false
        connection.finishComposingText()
        val start = cursor - before.length
        return connection.setSelection(start + found.first, start + found.last + 1)
    }

    /** Replaces the selection by what [change] makes of it, and returns whether it changed. */
    @JvmStatic fun edit(connection: RichInputConnection, change: (String) -> String): Boolean {
        val before = selection(connection) ?: return false
        if (before.length > MOST_CHARS) return false
        val after = change(before)
        if (after == before) return false
        val start = connection.expectedSelectionStart
        replace(connection, start, before, after)
        onEdited(start, before, after)
        return true
    }

    /** Remembers an edit that was made elsewhere, the change of case. */
    @JvmStatic fun onEdited(start: Int, before: String, after: String) {
        if (after != before) history.add(start, before, after)
    }

    /** Takes the last edit back, or returns false if there is none that still can be. */
    @JvmStatic fun undo(connection: RichInputConnection): Boolean {
        val edit = history.takeUndo { start, end -> textAt(connection, start, end) } ?: return false
        replace(connection, edit.start, edit.after, edit.before)
        return true
    }

    @JvmStatic fun selection(connection: RichInputConnection): String? =
        if (connection.hasSelection()) connection.getSelectedText(0)?.toString()?.takeIf { it.isNotEmpty() } else null

    private fun replace(connection: RichInputConnection, start: Int, old: String, new: String) {
        connection.beginBatchEdit()
        connection.finishComposingText()
        connection.setSelection(start + old.length, start + old.length)
        connection.deleteTextBeforeCursor(old.length)
        connection.commitText(new, 1)
        connection.setSelection(start, start + new.length)
        connection.endBatchEdit()
    }

    /** The field between [start] and [end], put together from what is around the cursor. */
    private fun textAt(connection: RichInputConnection, start: Int, end: Int): String? {
        val selectionStart = connection.expectedSelectionStart
        val selectionEnd = connection.expectedSelectionEnd
        if (selectionStart < 0) return null
        val from = min(start, selectionStart)
        val before = connection.getTextBeforeCursor(selectionStart - from, 0)?.toString().orEmpty()
        if (before.length != selectionStart - from) return null
        val after = connection.getTextAfterCursor(max(0, end - selectionEnd), 0)?.toString().orEmpty()
        val around = before + selection(connection).orEmpty() + after
        return if (end - from <= around.length) around.substring(start - from, end - from) else null
    }

    private val LEAVES_TEXT_ALONE = setOf(
        KeyCode.EDIT_TEXT, KeyCode.SEND_TASK, KeyCode.SEND_EVENT, KeyCode.UNDO, KeyCode.SHIFT, KeyCode.CAPS_LOCK,
        KeyCode.ALPHA, KeyCode.SYMBOL, KeyCode.SYMBOL_ALPHA, KeyCode.NUMPAD, KeyCode.DPAD, KeyCode.TOOLBAR_MORE,
        KeyCode.CLIPBOARD_COPY, KeyCode.CLIPBOARD_COPY_ALL, KeyCode.CLIPBOARD_SELECT_ALL, KeyCode.CLIPBOARD_SELECT_WORD,
        KeyCode.ARROW_LEFT, KeyCode.ARROW_RIGHT, KeyCode.ARROW_UP, KeyCode.ARROW_DOWN, KeyCode.WORD_LEFT, KeyCode.WORD_RIGHT,
        KeyCode.PAGE_UP, KeyCode.PAGE_DOWN, KeyCode.MOVE_START_OF_LINE, KeyCode.MOVE_END_OF_LINE,
        KeyCode.MOVE_START_OF_PAGE, KeyCode.MOVE_END_OF_PAGE,
        KeyCode.NOT_SPECIFIED, KeyCode.UNSPECIFIED,
    )
}
