// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.utils.ToolbarKey

/**
 * Adds the search key, switched on, to a clipboard toolbar saved before there was one.
 *
 * Upstream adds a new key switched off, which would leave the search somewhere nobody looks. A
 * toolbar that already names the key is returned as it is, so switching it off sticks.
 */
fun addSearchKeyOnce(pref: String): String {
    val keys = pref.split(Separators.ENTRY).toMutableList()
    if (keys.any { it.startsWith(ToolbarKey.SEARCH_CLIPBOARD.name + Separators.KV) }) return pref
    val close = keys.indexOfFirst { it.startsWith(ToolbarKey.CLOSE_HISTORY.name + Separators.KV) }
    keys.add(maxOf(close, 0), ToolbarKey.SEARCH_CLIPBOARD.name + Separators.KV + true)
    return keys.joinToString(Separators.ENTRY)
}
