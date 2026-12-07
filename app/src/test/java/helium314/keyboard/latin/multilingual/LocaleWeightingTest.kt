// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.multilingual

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The weights that decide how a second language's words compete with the one being typed.
 *
 * The numbers here are the whole feature: they are a multiplier on a suggestion's score, so a
 * language held at 0.7 loses nearly every close call and its words never reach the strip.
 */
class LocaleWeightingTest {
    private val max = 2

    @Test fun `a single language is never weighted down`() {
        assertEquals(1f, LocaleWeighting.weightForLocale(0, emptyList(), max, isGesturing = false))
        assertEquals(1f, LocaleWeighting.weightForLocale(2, emptyList(), max, isGesturing = false))
    }

    // The language being written in keeps its full score.
    @Test fun `the language in use scores in full`() {
        assertEquals(1f, LocaleWeighting.weightForLocale(2, listOf(0), max, isGesturing = false))
    }

    /**
     * The point of the change: a language you have not used for a couple of words used to be held
     * at 0.7 while typing, which is not a tie-break, it is a verdict -- its words lost even when
     * they matched what was typed far better. It now keeps 0.9, the same gentle bias gesture
     * input always had.
     */
    @Test fun `the other language keeps nine tenths of its score while you type`() {
        assertEquals(0.9f, LocaleWeighting.weightForLocale(0, listOf(2), max, isGesturing = false))
    }

    // Switching back has to feel immediate, so one committed word must close most of the gap.
    @Test fun `one word of the other language closes most of the gap`() {
        assertEquals(0.95f, LocaleWeighting.weightForLocale(1, listOf(2), max, isGesturing = false))
    }

    // Neither language is clearly in use: split the difference rather than pick one.
    @Test fun `tied languages are nudged equally`() {
        assertEquals(0.975f, LocaleWeighting.weightForLocale(2, listOf(2), max, isGesturing = false))
    }

    // Gesture input was already gentle and must not change.
    @Test fun `gesturing keeps the weights it already had`() {
        assertEquals(0.9f, LocaleWeighting.weightForLocale(0, listOf(2), max, isGesturing = true))
        assertEquals(0.95f, LocaleWeighting.weightForLocale(1, listOf(2), max, isGesturing = true))
        assertEquals(1f, LocaleWeighting.weightForLocale(2, listOf(0), max, isGesturing = true))
    }

    // A weight is a multiplier on a score; anything outside this range is a bug, not a bias.
    @Test fun `every weight stays a nudge`() {
        for (confidence in 0..4) {
            for (other in 0..4) {
                for (gesturing in listOf(true, false)) {
                    val w = LocaleWeighting.weightForLocale(confidence, listOf(other), max, gesturing)
                    assertTrue(w in 0.85f..1f, "weight $w for $confidence vs $other is not a nudge")
                }
            }
        }
    }
}
