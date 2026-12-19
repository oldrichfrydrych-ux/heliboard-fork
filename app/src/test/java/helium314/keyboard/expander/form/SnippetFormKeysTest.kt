// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which functional keys still work while a form is open.
 *
 * A pass-list rather than a block-list, because the cost of the two mistakes is not the same: a key
 * wrongly blocked is a key that does nothing until the form is closed, while a key wrongly let
 * through edits the user's text or moves the cursor out from under a form whose Done still intends
 * to replace what used to be in front of it. Upstream adds key codes; new ones should default to
 * blocked.
 */
class SnippetFormKeysTest {

    @Test fun `keys that change which keyboard is shown pass through`() {
        // An {input:Číslo} is filled in from the symbols or numpad layout, so these have to work or
        // the form cannot be answered at all.
        listOf(
            KeyCode.SHIFT, KeyCode.CAPS_LOCK, KeyCode.ALPHA, KeyCode.SYMBOL, KeyCode.SYMBOL_ALPHA,
            KeyCode.NUMPAD, KeyCode.LANGUAGE_SWITCH, KeyCode.IME_HIDE_UI, KeyCode.SETTINGS,
            KeyCode.TOGGLE_ONE_HANDED_MODE, KeyCode.TOGGLE_ONE_HANDED_MODE_2,
            KeyCode.SYSTEM_INPUT_METHOD_PICKER,
        ).forEach { assertTrue(SnippetFormKeys.passesWhileFormOpen(it), it.toString()) }
    }

    @Test fun `keys that edit the field or move the cursor are blocked`() {
        listOf(
            KeyCode.DELETE_WORD, KeyCode.ARROW_LEFT, KeyCode.ARROW_RIGHT, KeyCode.ARROW_UP,
            KeyCode.ARROW_DOWN, KeyCode.CLIPBOARD_PASTE, KeyCode.CLIPBOARD_CUT,
            KeyCode.CLIPBOARD_SELECT_WORD, KeyCode.CLIPBOARD_SELECT_ALL, KeyCode.UNDO, KeyCode.REDO,
            KeyCode.SNIPPETS, KeyCode.CLIPBOARD, KeyCode.EMOJI,
        ).forEach { assertFalse(SnippetFormKeys.passesWhileFormOpen(it), it.toString()) }
    }
}
