// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard

/**
 * The live keyboard as the decoder sees a layout, built once per layout.
 *
 * **The memoisation is not an optimisation.** Measured on the phone: with one key map per layout
 * the cached ideal path lengths take the gate walk from 1 305 µs to 867 µs, and with a fresh key
 * map per decode the same cache is a 20 % *regression*, because every lookup misses and a miss
 * costs more than the gate it replaces. Upstream keeps one `Keyboard` instance for the life of a
 * layout, so instance identity is exactly the right key.
 *
 * A key owns every character it can produce — its label first, then its popups — which is the rule
 * that lets a swipe over `c` decode `č`, and the same rule the recorded-gesture adapter follows.
 *
 * One slot, because a keyboard shows one layout at a time. Held in a single immutable holder
 * assigned to a `@Volatile` field, so the decode thread sees either the old pair or the new one and
 * never a half-updated one.
 */
object KeyboardKeyMap {

    private class Cached(val keyboard: Keyboard, val map: KeyMap)

    @Volatile private var cached: Cached? = null

    fun of(keyboard: Keyboard): KeyMap {
        cached?.let { if (it.keyboard === keyboard) return it.map }
        val map = KeyMap(keyboard.sortedKeys.map { rectOf(it) to labelsOf(it) })
        cached = Cached(keyboard, map)
        return map
    }

    /** Every string this key can produce. Empty for space, enter, shift and the rest, which have no
     *  letter to contribute; [KeyMap] ignores those. */
    internal fun labelsOf(key: Key): List<String> {
        val label = key.label
        val popups = key.popupKeys
        if (popups == null) return if (label == null) emptyList() else listOf(label)
        val out = ArrayList<String>(popups.size + 1)
        if (label != null) out.add(label)
        for (popup in popups) popup.mLabel?.let { out.add(it) }
        return out
    }

    internal fun rectOf(key: Key): KeyRect = KeyRect(key.x, key.y, key.width, key.height)
}
