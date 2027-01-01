// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.toolbar

import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.ToolbarKey.*
import helium314.keyboard.latin.utils.defaultToolbarPref
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which keys stand on the toolbar, which wait behind More, and how one gets from there to here. */
class ToolbarPlacesTest {
    @Test fun `the toolbar starts with the six keys that were agreed`() {
        assertEquals(listOf(UNDO, CLIPBOARD, SNIPPETS, EDIT_TEXT, PASTE, SETTINGS),
            ToolbarPlaces.onStrip(enabledIn(defaultToolbarPref)))
    }

    @Test fun `somebody's own toolbar keeps its first six`() {
        assertEquals(listOf(COPY, CUT, LEFT, RIGHT, UP, DOWN),
            ToolbarPlaces.onStrip(listOf(COPY, CUT, LEFT, RIGHT, UP, DOWN, UNDO, REDO)))
        assertEquals(listOf(COPY), ToolbarPlaces.onStrip(listOf(COPY)))
    }

    @Test fun `more holds what did not fit and then what is switched off`() {
        val pref = pref(COPY to true, SPLIT to false, CUT to true, LEFT to true, RIGHT to true, UP to true, DOWN to true, UNDO to true, REDO to true)
        assertEquals(listOf(UNDO, REDO, SPLIT), ToolbarPlaces.behindMore(pref))
    }

    @Test fun `more leaves out the keys that only work in the clipboard`() {
        val more = ToolbarPlaces.behindMore(defaultToolbarPref)
        for (key in listOf(CLEAR_CLIPBOARD, SEARCH_CLIPBOARD, CLOSE_HISTORY, BACKGROUND_GATHERING)) assertFalse(key in more, "$key")
        assertTrue(ONE_HANDED in more && REDO in more)
    }

    @Test fun `a key that is moved takes the last place and the one there goes to more`() {
        val before = pref(COPY to true, CUT to true, LEFT to true, RIGHT to true, UP to true, DOWN to true, UNDO to true, SPLIT to false)
        val after = ToolbarPlaces.moveToStrip(before, SPLIT)
        assertEquals(listOf(COPY, CUT, LEFT, RIGHT, UP, SPLIT), ToolbarPlaces.onStrip(enabledIn(after)))
        assertEquals(listOf(DOWN, UNDO), ToolbarPlaces.behindMore(after))
    }

    @Test fun `a key that is moved to a toolbar with room pushes nothing away`() {
        val after = ToolbarPlaces.moveToStrip(pref(SPLIT to false, COPY to true, CUT to true, UNDO to false), UNDO)
        assertEquals(listOf(COPY, CUT, UNDO), enabledIn(after))
        assertEquals(listOf(UNDO), enabledIn(ToolbarPlaces.moveToStrip(pref(COPY to false, UNDO to false), UNDO)))
    }

    @Test fun `a toolbar nobody has arranged gets the new order`() {
        val old = listOf(SETTINGS, VOICE, CLIPBOARD, SNIPPETS, UNDO, REDO, SELECT_WORD, EDIT_TEXT, COPY, PASTE, LEFT, RIGHT)
        fun saved(on: List<ToolbarKey>) = (on.map { it to true } + (ToolbarKey.entries - on.toSet()).map { it to false }).toTypedArray()
        assertEquals(defaultToolbarPref, ToolbarPlaces.newOrderOnce(pref(*saved(old))))
        assertEquals(defaultToolbarPref, ToolbarPlaces.newOrderOnce(pref(*saved(old - SNIPPETS))), "saved before there were snippets")
        val own = pref(*saved(old - VOICE))
        assertEquals(own, ToolbarPlaces.newOrderOnce(own))
        assertEquals(defaultToolbarPref, ToolbarPlaces.newOrderOnce(defaultToolbarPref))
    }

    @Test fun `a clipboard strip nobody has arranged keeps clear and search`() {
        val old = listOf(CLEAR_CLIPBOARD, UP, DOWN, LEFT, RIGHT, UNDO, CUT, COPY, PASTE, SELECT_WORD, SEARCH_CLIPBOARD, CLOSE_HISTORY)
        fun saved(on: List<ToolbarKey>) = pref(*(on.map { it to true } + (ToolbarKey.entries - on.toSet()).map { it to false }).toTypedArray())
        assertEquals(listOf(CLEAR_CLIPBOARD, SEARCH_CLIPBOARD), enabledIn(ToolbarPlaces.newClipboardOrderOnce(saved(old))))
        assertEquals(saved(old - CUT), ToolbarPlaces.newClipboardOrderOnce(saved(old - CUT)))
    }

    private fun pref(vararg keys: Pair<ToolbarKey, Boolean>) = ToolbarPlaces.write(keys.toList())
    private fun enabledIn(pref: String) = ToolbarPlaces.read(pref).filter { it.second }.map { it.first }
}
