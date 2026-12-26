// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.utils.ToolbarKey

/**
 * Adds the text edit key, switched on, to a toolbar saved before there was one.
 *
 * Upstream adds a new key switched off, where nobody would find it. A toolbar that already names
 * the key is returned as it is, so switching it off sticks.
 */
fun addEditTextKeyOnce(pref: String): String {
    val keys = pref.split(Separators.ENTRY).toMutableList()
    if (keys.any { it.startsWith(ToolbarKey.EDIT_TEXT.name + Separators.KV) }) return pref
    val selectWord = keys.indexOf(ToolbarKey.SELECT_WORD.name + Separators.KV + true)
    val last = keys.indexOfLast { it.endsWith(Separators.KV + true) }
    keys.add((if (selectWord >= 0) selectWord else last) + 1, ToolbarKey.EDIT_TEXT.name + Separators.KV + true)
    return keys.joinToString(Separators.ENTRY)
}
