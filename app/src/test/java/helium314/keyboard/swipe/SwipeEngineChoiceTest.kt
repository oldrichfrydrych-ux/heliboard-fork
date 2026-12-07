// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which engine answers a gesture.
 *
 * The spec wants the choice "explicit and visible in settings, so a bad engine can be swapped out
 * without a rebuild" — and the default has to be the one that changes nothing for a user who
 * sideloaded the library and everything for a user who did not.
 *
 * The decision is expressed as "may the built-in decoder answer, given that the native one did or
 * did not", because that is the only question the routing asks.
 */
class SwipeEngineChoiceTest {

    /** The default. The library decodes when it is there, and this fork's decoder fills the silence
     *  when it is not — which is the whole point of having built one. */
    @Test fun automaticLetsTheLibraryAnswerWhenItDid() {
        assertFalse(SwipeEngineChoice.AUTO.builtInAnswers(nativeAnswered = true))
    }

    @Test fun automaticAnswersWhenTheLibrarySaidNothing() {
        assertTrue(SwipeEngineChoice.AUTO.builtInAnswers(nativeAnswered = false))
    }

    /** For comparing engines, and for falling back if ours turns out worse on a given language. */
    @Test fun theLibraryOnlyChoiceNeverLetsOursAnswer() {
        assertFalse(SwipeEngineChoice.NATIVE.builtInAnswers(nativeAnswered = false))
        assertFalse(SwipeEngineChoice.NATIVE.builtInAnswers(nativeAnswered = true))
    }

    /** The other direction, which is what makes a comparison possible at all: ours wins even where
     *  the library has an answer. */
    @Test fun theBuiltInChoiceAnswersEvenWhenTheLibraryDid() {
        assertTrue(SwipeEngineChoice.BUILT_IN.builtInAnswers(nativeAnswered = true))
    }

    @Test fun theStoredValuesMapToTheChoices() {
        assertEquals(SwipeEngineChoice.AUTO, SwipeEngineChoice.from("auto"))
        assertEquals(SwipeEngineChoice.NATIVE, SwipeEngineChoice.from("native"))
        assertEquals(SwipeEngineChoice.BUILT_IN, SwipeEngineChoice.from("builtin"))
    }

    /** A preference written by a newer build, or never written at all, must not disable gesture
     *  typing — it falls back to the default rather than to nothing. */
    @Test fun anUnknownOrMissingValueIsTheDefault() {
        assertEquals(SwipeEngineChoice.AUTO, SwipeEngineChoice.from(null))
        assertEquals(SwipeEngineChoice.AUTO, SwipeEngineChoice.from(""))
        assertEquals(SwipeEngineChoice.AUTO, SwipeEngineChoice.from("neural-something"))
    }

    /** Every choice has a stored value, and the round trip holds — a value that does not survive
     *  being written and read is a setting that silently resets. */
    @Test fun everyChoiceSurvivesARoundTrip() {
        for (choice in SwipeEngineChoice.entries) {
            assertEquals(choice, SwipeEngineChoice.from(choice.stored))
        }
    }
}
