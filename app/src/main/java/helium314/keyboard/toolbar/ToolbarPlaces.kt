// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.toolbar

import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.defaultClipboardToolbarPref
import helium314.keyboard.latin.utils.defaultToolbarPref

/**
 * Which keys stand on the toolbar and which wait behind More.
 *
 * The toolbar has as many places as fit a phone without scrolling, so a key is always where the
 * thumb has learned it. The setting stays the list it has always been, on or off and in order: the
 * first six that are on get the places.
 */
object ToolbarPlaces {
    const val ON_STRIP = 6

    /** What is on in a new installation, the six on the toolbar first. */
    val DEFAULT = listOf(
        ToolbarKey.UNDO, ToolbarKey.CLIPBOARD, ToolbarKey.SNIPPETS, ToolbarKey.EDIT_TEXT, ToolbarKey.PASTE, ToolbarKey.SETTINGS,
        ToolbarKey.REDO, ToolbarKey.COPY, ToolbarKey.SELECT_WORD, ToolbarKey.VOICE, ToolbarKey.LEFT, ToolbarKey.RIGHT,
    )

    /** What was on until there was a More. */
    private val OLD_DEFAULT = listOf(
        ToolbarKey.SETTINGS, ToolbarKey.VOICE, ToolbarKey.CLIPBOARD, ToolbarKey.UNDO, ToolbarKey.REDO,
        ToolbarKey.SELECT_WORD, ToolbarKey.COPY, ToolbarKey.PASTE, ToolbarKey.LEFT, ToolbarKey.RIGHT,
    )

    private val OLD_CLIPBOARD_DEFAULT = listOf(
        ToolbarKey.CLEAR_CLIPBOARD, ToolbarKey.UP, ToolbarKey.DOWN, ToolbarKey.LEFT, ToolbarKey.RIGHT, ToolbarKey.UNDO,
        ToolbarKey.CUT, ToolbarKey.COPY, ToolbarKey.PASTE, ToolbarKey.SELECT_WORD, ToolbarKey.CLOSE_HISTORY,
    )

    /** Came later, switched on in some saved toolbars and off in others. */
    private val ADDED = setOf(ToolbarKey.SNIPPETS, ToolbarKey.EDIT_TEXT)

    /** Off unless somebody switches them on: the first three do nothing outside the clipboard. */
    private val NOT_OFFERED = setOf(
        ToolbarKey.CLEAR_CLIPBOARD, ToolbarKey.SEARCH_CLIPBOARD, ToolbarKey.CLOSE_HISTORY, ToolbarKey.BACKGROUND_GATHERING,
    )

    fun onStrip(enabled: List<ToolbarKey>): List<ToolbarKey> = enabled.take(ON_STRIP)

    /** The keys that are on but did not fit, then those that are off. */
    fun behindMore(pref: String): List<ToolbarKey> {
        val (on, off) = read(pref).partition { it.second }
        return on.drop(ON_STRIP).map { it.first } + off.map { it.first }.filterNot { it in NOT_OFFERED }
    }

    /** Puts [key] on the last place of the toolbar. What stood there becomes the first behind More. */
    fun moveToStrip(pref: String, key: ToolbarKey): String {
        val keys = read(pref).filterNot { it.first == key }.toMutableList()
        val on = keys.indices.filter { keys[it].second }
        val at = if (on.size >= ON_STRIP) on[ON_STRIP - 1] else on.lastOrNull()?.plus(1) ?: 0
        keys.add(at, key to true)
        return write(keys)
    }

    /** The new default for a toolbar that still is the old one. One that somebody arranged stays. */
    fun newOrderOnce(pref: String): String {
        val on = read(pref).filter { it.second }.map { it.first }
        return if (on.filterNot { it in ADDED } == OLD_DEFAULT) defaultToolbarPref else pref
    }

    /** The same for the keys above the clipboard. */
    fun newClipboardOrderOnce(pref: String): String {
        val on = read(pref).filter { it.second }.map { it.first }
        return if (on - ToolbarKey.SEARCH_CLIPBOARD == OLD_CLIPBOARD_DEFAULT) defaultClipboardToolbarPref else pref
    }

    fun read(pref: String): List<Pair<ToolbarKey, Boolean>> = pref.split(Separators.ENTRY).mapNotNull { entry ->
        val name = entry.substringBefore(Separators.KV)
        ToolbarKey.entries.firstOrNull { it.name == name }?.to(entry.endsWith(Separators.KV + true))
    }

    fun write(keys: List<Pair<ToolbarKey, Boolean>>): String =
        keys.joinToString(Separators.ENTRY) { it.first.name + Separators.KV + it.second }
}
