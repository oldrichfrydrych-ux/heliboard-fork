// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.form

import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode

/**
 * Which functional keys still do their ordinary work while a snippet form is open.
 *
 * A pass-list, not a block-list, because the two mistakes do not cost the same. A key wrongly
 * blocked does nothing until the form is closed. A key wrongly let through edits the field or moves
 * the cursor out from under a form whose Done still means "replace what is in front of the cursor"
 * -- and then Done takes a bite out of the user's own text. Upstream adds key codes over time, and
 * a new one should arrive blocked rather than arrive as a hole.
 *
 * What passes is what the user needs to answer the form at all: the keyboards -- an `{input:Číslo}`
 * is filled in from the symbols or numpad layout -- plus putting the keyboard away, the settings and
 * the system's own input-method picker.
 */
object SnippetFormKeys {

    private val PASSES = setOf(
        KeyCode.SHIFT,
        KeyCode.CAPS_LOCK,
        KeyCode.ALPHA,
        KeyCode.SYMBOL,
        KeyCode.SYMBOL_ALPHA,
        KeyCode.NUMPAD,
        KeyCode.LANGUAGE_SWITCH,
        KeyCode.IME_HIDE_UI,
        KeyCode.SETTINGS,
        KeyCode.TOGGLE_ONE_HANDED_MODE,
        KeyCode.TOGGLE_ONE_HANDED_MODE_2,
        KeyCode.SYSTEM_INPUT_METHOD_PICKER,
    )

    @JvmStatic
    fun passesWhileFormOpen(keyCode: Int): Boolean = keyCode in PASSES
}
