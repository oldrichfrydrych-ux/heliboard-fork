// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Which key a letter lives on.
 *
 * The interesting case is Czech: accented letters are popup keys over their base key, which is why
 * swiping c-e-s-k-y can give `česky` at all. The map therefore treats a key's popups as the same
 * key, and that one rule covers both the live keyboard and a recorded one.
 */
class KeyMapTest {
    private val map = KeyMap(listOf(
        KeyRect(0, 0, 10, 10) to listOf("c", "č", "ć"),
        KeyRect(10, 0, 10, 10) to listOf("e", "é", "ě"),
        KeyRect(20, 0, 10, 10) to listOf(" "),
    ))

    @Test fun aLetterIsFoundOnItsOwnKey() {
        assertEquals(5f to 5f, map.centreOf('c'))
    }

    /** Czech accents are popups over their base key, which is why swiping c-e-s-k-y gives česky. */
    @Test fun anAccentedLetterIsFoundOnItsBaseKey() {
        assertEquals(5f to 5f, map.centreOf('č'))
        assertEquals(15f to 5f, map.centreOf('ě'))
    }

    @Test fun matchingIgnoresCase() {
        assertEquals(5f to 5f, map.centreOf('C'))
    }

    @Test fun aLetterNotOnTheLayoutIsNotFound() {
        assertNull(map.centreOf('ж'))
    }

    /**
     * Deciding which keys a stroke passed near means measuring to each key once, and a key owns
     * every character it can produce — so `č` is near whenever `c` is, for one distance test rather
     * than three. Iterating the char-to-key map instead would measure to the same key once per
     * popup.
     */
    @Test fun eachDistinctKeyIsListedOnceWithEveryLetterItProduces() {
        assertEquals(3, map.keys.size)
        val (rect, chars) = map.keys.first { 'c' in it.second }
        assertEquals(KeyRect(0, 0, 10, 10), rect)
        assertEquals(listOf('c', 'č', 'ć'), chars)
    }

    /**
     * The unboxed width, for the one caller that asks per candidate word rather than per letter
     * group: a `Float?` is a boxed `Float`, and that box was the last allocation left in the
     * scorer's hot loop after its buffers were pooled.
     */
    @Test fun theUnboxedWidthMatchesTheNullableOneAndIsNaNOffTheLayout() {
        assertEquals(10f, map.widthOrNaN('c'))
        assertEquals(map.widthOf('ě'), map.widthOrNaN('ě'))
        assertTrue(map.widthOrNaN('ж').isNaN())
    }

    /** A key whose label is not a letter is still a key, and a stroke crosses it like any other. */
    @Test fun aKeyWithANonLetterLabelIsListedToo() {
        assertTrue(map.keys.any { ' ' in it.second })
    }

    /** Review Focus: a word the layout cannot spell can never be a candidate. */
    @Test fun coversSaysWhetherEveryLetterIsOnTheLayout() {
        // only c/č/ć and e/é/ě are on this fixture, so a word is covered exactly when it uses them
        assertTrue(map.covers("čec"))
        assertFalse(map.covers("žena"))
    }

    /** The location channel measures misses in key widths, so it has to ask the layout how wide a
     *  key is — the same number means something different on a phone and on a tablet. */
    @Test fun theWidthOfALettersKeyIsAvailable() {
        assertEquals(10f, map.widthOf('č'))
        assertNull(map.widthOf('ж'))
    }

    /** Review Focus: a space or a modifier is a key like any other to this map. */
    @Test fun aNonLetterKeyIsStillAKey() {
        assertEquals(25f to 5f, map.centreOf(' '))
    }
}
