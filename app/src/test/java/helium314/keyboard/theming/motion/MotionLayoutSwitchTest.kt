// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.theming.motion

import helium314.keyboard.keyboard.KeyboardElement.ALPHABET
import helium314.keyboard.keyboard.KeyboardElement.ALPHABET_AUTOMATIC_SHIFTED
import helium314.keyboard.keyboard.KeyboardElement.ALPHABET_MANUAL_SHIFTED
import helium314.keyboard.keyboard.KeyboardElement.ALPHABET_SHIFT_LOCKED
import helium314.keyboard.keyboard.KeyboardElement.DPAD
import helium314.keyboard.keyboard.KeyboardElement.NUMPAD
import helium314.keyboard.keyboard.KeyboardElement.PHONE
import helium314.keyboard.keyboard.KeyboardElement.PHONE_SYMBOLS
import helium314.keyboard.keyboard.KeyboardElement.SYMBOLS
import helium314.keyboard.keyboard.KeyboardElement.SYMBOLS_SHIFTED
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class MotionLayoutSwitchTest {
    @Test fun changingCategoryAnimates() {
        assertTrue(MotionSpec.animatesBetween(ALPHABET, SYMBOLS))
        assertTrue(MotionSpec.animatesBetween(SYMBOLS, ALPHABET))
        assertTrue(MotionSpec.animatesBetween(ALPHABET, NUMPAD))
        assertTrue(MotionSpec.animatesBetween(ALPHABET, DPAD))
    }

    // the whole point of the rule: setKeyboard runs on every shift press and every
    // auto-capitalisation, and the board must not re-rise mid-sentence
    @Test fun shiftChangesDoNotAnimate() {
        assertFalse(MotionSpec.animatesBetween(ALPHABET, ALPHABET_AUTOMATIC_SHIFTED))
        assertFalse(MotionSpec.animatesBetween(ALPHABET_AUTOMATIC_SHIFTED, ALPHABET))
        assertFalse(MotionSpec.animatesBetween(ALPHABET_MANUAL_SHIFTED, ALPHABET_SHIFT_LOCKED))
        assertFalse(MotionSpec.animatesBetween(SYMBOLS, SYMBOLS_SHIFTED))
    }

    @Test fun theSameElementDoesNotAnimate() {
        // covers orientation changes and subtype switches, which rebuild with the same element
        assertFalse(MotionSpec.animatesBetween(ALPHABET, ALPHABET))
        assertFalse(MotionSpec.animatesBetween(NUMPAD, NUMPAD))
    }

    @Test fun theFirstKeyboardOfASessionDoesNotAnimate() {
        assertFalse(MotionSpec.animatesBetween(null, ALPHABET))
    }

    @Test fun numberLayoutsAreOneCategory() {
        assertFalse(MotionSpec.animatesBetween(PHONE, PHONE_SYMBOLS))
        assertFalse(MotionSpec.animatesBetween(NUMPAD, PHONE))
    }
}
