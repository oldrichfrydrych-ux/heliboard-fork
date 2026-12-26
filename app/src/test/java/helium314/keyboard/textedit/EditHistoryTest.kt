// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditHistoryTest {

    private val history = EditHistory()
    private var field = "řekl  kůň dost"
    private val textAt = { start: Int, end: Int -> if (end <= field.length) field.substring(start, end) else null }

    private fun edit(start: Int, before: String, after: String) {
        field = field.replaceRange(start, start + before.length, after)
        history.add(start, before, after)
    }

    private fun undo(): Boolean {
        val edit = history.takeUndo(textAt) ?: return false
        field = field.replaceRange(edit.start, edit.start + edit.after.length, edit.before)
        return true
    }

    @Test fun `each edit is taken back by one step`() {
        edit(0, "řekl  kůň", "rekl  kun")
        edit(0, "rekl  kun", "rekl kun")
        assertTrue(undo())
        assertEquals("rekl  kun dost", field)
        assertTrue(undo())
        assertEquals("řekl  kůň dost", field)
        assertFalse(undo())
    }

    @Test fun `once the text there has changed nothing is taken back, then or later`() {
        edit(0, "řekl", "rekl")
        field = "něco jiného"
        assertNull(history.takeUndo(textAt))
        field = "rekl  kůň dost"
        assertNull(history.takeUndo(textAt))
        assertFalse(history.canUndo)
    }

    @Test fun `forgetting leaves nothing to take back`() {
        edit(0, "řekl", "rekl")
        assertTrue(history.canUndo)
        history.forget()
        assertFalse(history.canUndo)
        assertFalse(undo())
    }
}
