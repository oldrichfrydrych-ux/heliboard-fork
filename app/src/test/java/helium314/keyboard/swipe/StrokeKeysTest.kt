// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which keys a stroke went near.
 *
 * Replaying 11 872 recorded gestures left the p95 decode scoring 2 000 words, because the two key
 * gates only look at a word's *ends* — every word with the right first and last letter survives to
 * be scored, however little the stroke has to do with its middle. This is the missing third cheap
 * test: computed once per gesture, it answers "did the finger pass near this letter?" in one lookup.
 */
class StrokeKeysTest {
    /** c e s k y in a row, ten wide: c at 5, e at 15, s at 25, k at 35, y at 45. */
    private val map = KeyMap(listOf(
        KeyRect(0, 0, 10, 10) to listOf("c", "č"),
        KeyRect(10, 0, 10, 10) to listOf("e", "ě"),
        KeyRect(20, 0, 10, 10) to listOf("s", "š"),
        KeyRect(30, 0, 10, 10) to listOf("k"),
        KeyRect(40, 0, 10, 10) to listOf("y", "ý"),
    ))

    /** A stroke along the left three keys only. */
    private val leftward = listOf(
        SwipePoint(5f, 5f, 0), SwipePoint(15f, 5f, 50), SwipePoint(25f, 5f, 100),
    )

    @Test fun aKeyTheStrokeRanOverWasTraversed() {
        val keys = StrokeKeys.of(leftward, map, radiusInKeyWidths = 1f)
        assertTrue(keys.traversed("ces"))
    }

    /**
     * `k` sits one key width past where the stroke stopped. Note how tight the margin is: on a row
     * of adjacent keys the centres are exactly one width apart, so a radius of 1.0 would reach the
     * next key over and this gate would wave through every word with a letter beside the path.
     */
    @Test fun aKeyTheStrokeNeverApproachedWasNot() {
        val keys = StrokeKeys.of(leftward, map, radiusInKeyWidths = 0.9f)
        assertFalse(keys.traversed("cek"))
    }

    /**
     * A key answers for its popups, so a stroke over `c` is a stroke over `č`. Without this the
     * gate would reject every accented Czech word and the feature would look broken in exactly the
     * language it is being built for.
     */
    @Test fun aPopupLetterIsTraversedWheneverItsBaseKeyIs() {
        val keys = StrokeKeys.of(leftward, map, radiusInKeyWidths = 1f)
        assertTrue(keys.traversed("češ"))
    }

    @Test fun matchingIgnoresCase() {
        assertTrue(StrokeKeys.of(leftward, map, radiusInKeyWidths = 1f).traversed("CES"))
    }

    /**
     * The radius is in key widths, and it is the gate's whole tuning story: too tight and a genuine
     * trace that cut a corner is thrown away, too loose and the gate stops discriminating. Widening
     * it can only ever add keys.
     */
    @Test fun aWiderRadiusReachesKeysATighterOneDoesNot() {
        assertFalse(StrokeKeys.of(leftward, map, radiusInKeyWidths = 0.6f).traversed("cek"))
        assertTrue(StrokeKeys.of(leftward, map, radiusInKeyWidths = 1.6f).traversed("cek"))
    }

    /**
     * Sweeping the radius on 1 872 recorded Czech gestures showed this gate rejecting a third of
     * the correct answers at 0.75 key widths — real fingers round corners by more than a key width,
     * so "near every letter" is simply not true of genuine traces. The question that leaves is
     * whether it is *one* badly cut corner per word, so the gate has to be able to forgive a few.
     */
    @Test fun aGateThatForgivesOneMissAcceptsAWordWithOneLetterOff() {
        val keys = StrokeKeys.of(leftward, map, radiusInKeyWidths = 0.9f)
        assertFalse(keys.traversed("cek"))
        assertTrue(keys.traversed("cek", allowedMisses = 1))
    }

    @Test fun aForgivingGateStillRejectsAWordWithTooManyLettersOff() {
        val keys = StrokeKeys.of(leftward, map, radiusInKeyWidths = 0.9f)
        assertFalse(keys.traversed("cky", allowedMisses = 1), "both k and y are off the stroke")
        assertTrue(keys.traversed("cky", allowedMisses = 2))
    }

    /** A letter the layout cannot produce was never traversed, whatever the radius. */
    @Test fun aLetterOffTheLayoutIsNeverTraversed() {
        assertFalse(StrokeKeys.of(leftward, map, radiusInKeyWidths = 99f).traversed("жena"))
    }

    @Test fun anEmptyStrokeTraversesNothing() {
        assertFalse(StrokeKeys.of(emptyList(), map, radiusInKeyWidths = 1f).traversed("ces"))
    }
}
