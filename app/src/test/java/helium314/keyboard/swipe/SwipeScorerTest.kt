// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * How well a gesture matches a word.
 *
 * Two channels and a prior. **Location** asks whether the path went near the right keys;
 * **shape** asks whether it traced the right form, after translation and scale are taken out, so
 * a big sloppy swipe and a small tidy one of the same word agree. The dictionary's prior breaks
 * ties between words the gesture cannot distinguish.
 */
class SwipeScorerTest {
    // three keys in a row, 10 wide: h at 5, e at 15, y at 25
    private val map = KeyMap(listOf(
        KeyRect(0, 0, 10, 10) to listOf("h"),
        KeyRect(10, 0, 10, 10) to listOf("e"),
        KeyRect(20, 0, 10, 10) to listOf("y"),
    ))
    private val weights = ScoreWeights()

    @Test fun theIdealPathRunsThroughEachLettersKeyCentre() {
        val ideal = SwipeScorer.idealPath("hey", map, count = 3)!!
        assertEquals(listOf(5f, 15f, 25f), ideal.map { it.x })
    }

    @Test fun aWordTheLayoutCannotSpellHasNoIdealPath() {
        assertNull(SwipeScorer.idealPath("žok", map))
    }

    @Test fun theRightWordScoresBetterThanTheWrongOne() {
        val path = SwipePath.resample(listOf(SwipePoint(5f, 5f, 0), SwipePoint(25f, 5f, 100)), 32)
        val hey = SwipeScorer.score(path, IndexedWord("hey", 0.5f), map, weights)!!
        val he = SwipeScorer.score(path, IndexedWord("he", 0.5f), map, weights)!!
        assertTrue(hey > he, "expected hey ($hey) to beat he ($he)")
    }

    /** The shape channel is why a big sloppy swipe and a small tidy one of the same word agree. */
    @Test fun theShapeScoreIgnoresTranslationAndScale() {
        val small = SwipePath.resample(listOf(SwipePoint(0f, 0f, 0), SwipePoint(10f, 10f, 10)), 16)
        val big = SwipePath.resample(listOf(SwipePoint(100f, 100f, 0), SwipePoint(300f, 300f, 10)), 16)
        assertEquals(SwipeScorer.shapeScore(small, small), SwipeScorer.shapeScore(small, big), 0.01f)
    }

    @Test fun theLocationScoreFallsAsThePathMissesTheKeys() {
        val ideal = SwipeScorer.idealPath("hey", map, count = 16)!!
        val near = SwipePath.resample(listOf(SwipePoint(5f, 6f, 0), SwipePoint(25f, 6f, 10)), 16)
        val far = SwipePath.resample(listOf(SwipePoint(5f, 90f, 0), SwipePoint(25f, 90f, 10)), 16)
        assertTrue(SwipeScorer.locationScore(near, ideal, 10f) > SwipeScorer.locationScore(far, ideal, 10f))
    }

    @Test fun thePriorBreaksATieBetweenTwoEquallyShapedWords() {
        val path = SwipePath.resample(listOf(SwipePoint(5f, 5f, 0), SwipePoint(15f, 5f, 10)), 16)
        val common = SwipeScorer.score(path, IndexedWord("he", 1f), map, weights)!!
        val rare = SwipeScorer.score(path, IndexedWord("he", 0f), map, weights)!!
        assertTrue(common > rare)
    }

    /** Review Focus: a tap has no shape. */
    @Test fun anEmptyPathCannotBeScored() {
        assertNull(SwipeScorer.score(emptyList(), IndexedWord("hey", 0.5f), map, weights))
    }

    /** A single letter is a tap, not a gesture, so it has no path to compare against. */
    @Test fun aOneLetterWordHasNoIdealPath() {
        assertNull(SwipeScorer.idealPath("h", map))
    }

    /**
     * The combiner divides by the weights' sum, so at zero there is nothing to divide by.
     *
     * It must return `0f` — a real score, meaning "nothing to recommend this word" — and never
     * `NaN`, which [SwipeDecoder] reads as "cannot be scored on this layout". Asserted here rather
     * than through the harness, because a decoder filtering on `!isNaN() && score >= floor`
     * rejects both and so cannot tell them apart: the empty strip looks the same either way.
     */
    @Test fun allZeroWeightsScoreZeroRatherThanNaN() {
        val workspace = ScoreWorkspace()
        assertTrue(workspace.prepare(SwipeScorer.idealPath("hey", map)!!))
        val score = SwipeScorer.scoreOrNaN(
            workspace, IndexedWord("hey", 0.5f), map, ScoreWeights(0f, 0f, 0f))
        assertEquals(0f, score)
    }

    /**
     * The weights are a measurement, not a preference.
     *
     * Swept on 2026-12-08 over 1 872 recorded Czech gestures and 10 000 English ones. Only the
     * prior moved, and `shape` stayed where it was on purpose: the replay's prior channel is
     * partly an answer key, and the one slice of the grid free of that — the `prior = 0` column —
     * says `shape = 1f` is at or near optimal on all four batches. See
     * `docs/superpowers/notes/2026-12-08-swipe-weight-sweep.md`. `location` is 1f by construction:
     * the combiner divides by the weights' sum, so only the ratios mean anything.
     *
     * Pinned because `prior` was a starting guess that went unquestioned for three phases, and an
     * edit that quietly restored it would look like tidying.
     */
    @Test fun theShippedWeightsAreTheMeasuredOnes() {
        assertEquals(1f, ScoreWeights().location)
        assertEquals(1f, ScoreWeights().shape)
        assertEquals(0.6f, ScoreWeights().prior)
    }
}
