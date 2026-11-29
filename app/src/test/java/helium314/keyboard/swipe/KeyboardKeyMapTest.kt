// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.internal.PopupKeySpec
import org.mockito.Mockito
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The live keyboard as the decoder sees a layout.
 *
 * Two jobs. One is the rule the recorded adapter already follows — a key owns every character it
 * can produce, its label and its popups, which is what lets a swipe over `c` decode `č`. The other
 * is **memoisation, and it is not an optimisation**: measured on the phone, building a key map per
 * decode turns the ideal-length cache from a 1.5x speed-up into a 20 % regression. The plan makes
 * one key map per layout a global constraint, and this is where it is kept.
 *
 * The keys are stand-ins supplying geometry; the popup specs are real, and so is everything
 * asserted about the key map they produce.
 */
class KeyboardKeyMapTest {

    private fun key(x: Int, y: Int, w: Int, h: Int, label: String?, vararg popups: String): Key {
        val key = Mockito.mock(Key::class.java)
        Mockito.`when`(key.x).thenReturn(x)
        Mockito.`when`(key.y).thenReturn(y)
        Mockito.`when`(key.width).thenReturn(w)
        Mockito.`when`(key.height).thenReturn(h)
        Mockito.`when`(key.label).thenReturn(label)
        Mockito.`when`(key.popupKeys).thenReturn(
            if (popups.isEmpty()) null
            else popups.map { PopupKeySpec(it, false, Locale.ROOT) }.toTypedArray()
        )
        return key
    }

    private fun keyboard(vararg keys: Key): Keyboard {
        val keyboard = Mockito.mock(Keyboard::class.java)
        Mockito.`when`(keyboard.sortedKeys).thenReturn(keys.toList())
        return keyboard
    }

    @Test fun aLetterIsFoundAtItsKeysCentre() {
        val map = KeyboardKeyMap.of(keyboard(key(0, 0, 10, 10, "c")))
        assertEquals(5f to 5f, map.centreOf('c'))
    }

    /** The Czech rule: an accent is a popup over its base key, so it decodes from the base key. */
    @Test fun aPopupLetterIsFoundOnItsBaseKey() {
        val map = KeyboardKeyMap.of(keyboard(key(0, 0, 10, 10, "c", "č", "ć")))
        assertEquals(map.centreOf('c'), map.centreOf('č'))
        assertEquals(map.centreOf('c'), map.centreOf('ć'))
    }

    @Test fun aKeysWidthIsTheWidthTheDecoderMeasuresIn() {
        val map = KeyboardKeyMap.of(keyboard(key(0, 0, 42, 10, "c")))
        assertEquals(42f, map.widthOf('c'))
    }

    /** Space, enter, shift and the rest have no letter to contribute and must not break the map. */
    @Test fun aKeyWithNoLabelContributesNothing() {
        val map = KeyboardKeyMap.of(keyboard(key(0, 0, 10, 10, null), key(10, 0, 10, 10, "c")))
        assertEquals(15f to 5f, map.centreOf('c'))
    }

    /**
     * The global constraint. One key map per layout, reused for every gesture on it — the phone
     * measurement says a fresh one per decode costs 20 %.
     */
    @Test fun theSameKeyboardGivesTheSameKeyMapBack() {
        val board = keyboard(key(0, 0, 10, 10, "c"))
        assertSame(KeyboardKeyMap.of(board), KeyboardKeyMap.of(board))
    }

    @Test fun aNewKeyboardGetsItsOwnKeyMap() {
        val one = KeyboardKeyMap.of(keyboard(key(0, 0, 10, 10, "c")))
        val other = KeyboardKeyMap.of(keyboard(key(0, 0, 20, 20, "c")))
        assertNotSame(one, other)
        assertEquals(20f, other.widthOf('c'))
    }

    /** A layout switched away from and back to is a new `Keyboard`, so the cache must not hand out
     *  the first one's geometry — the single slot has to be replaced, not kept. */
    @Test fun switchingBackGivesTheGeometryOfTheCurrentKeyboard() {
        val narrow = keyboard(key(0, 0, 10, 10, "c"))
        val wide = keyboard(key(0, 0, 30, 30, "c"))
        KeyboardKeyMap.of(narrow)
        KeyboardKeyMap.of(wide)
        assertEquals(10f, KeyboardKeyMap.of(narrow).widthOf('c'))
    }

    @Test fun aKeyboardWithNoKeysGivesAnEmptyMap() {
        assertTrue(KeyboardKeyMap.of(keyboard()).centreOf('c') == null)
    }
}
