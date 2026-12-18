// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * When a backspace after a gesture is an ask for alternatives, and when it is a deletion.
 *
 * The decision lives here rather than in `InputLogic.handleBackspaceEvent` so that it can be tested
 * at all; the hook there stays a single `if` whose other terms -- key repeat, delete-word, composing,
 * batch mode -- are its own.
 */
class SwipeAlternativesTest {

    @AfterTest fun clear() = SwipeAlternatives.reset()

    @Test fun theFirstBackspaceOnAGesturedWordOffersAlternatives() {
        assertTrue(SwipeAlternatives.wouldOffer("hello"))
    }

    /**
     * The answer to the assignment's open question.
     *
     * A user who has looked at the alternatives and wants none of them wants the word gone, so the
     * second press falls through to the deletion that exists today.
     */
    @Test fun theSecondBackspaceOnTheSameWordDeletesInstead() {
        SwipeAlternatives.offered("hello")

        assertFalse(SwipeAlternatives.wouldOffer("hello"), "the panel would have opened twice")
    }

    @Test fun aDifferentGesturedWordOffersAgain() {
        SwipeAlternatives.offered("hello")

        assertTrue(SwipeAlternatives.wouldOffer("goodbye"))
    }

    @Test fun resetReArmsIt() {
        SwipeAlternatives.offered("hello")

        SwipeAlternatives.reset()

        assertTrue(SwipeAlternatives.wouldOffer("hello"), "a new field still had the old word primed")
    }

    /**
     * The reason `wouldOffer` and `offered` are two calls.
     *
     * Only the strip knows whether there is anything past it to show, and it says so by returning
     * false from `showMoreSuggestions()`. Asking is not being offered: a press that produced no panel
     * must not spend the user's one non-destructive keystroke.
     */
    @Test fun merelyAskingDoesNotCountAsHavingOffered() {
        assertTrue(SwipeAlternatives.wouldOffer("hello"))

        assertTrue(SwipeAlternatives.wouldOffer("hello"), "asking alone armed the deletion")
    }
}
