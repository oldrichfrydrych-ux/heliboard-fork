// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.ScoreWeights

/**
 * The points every weight sweep runs, in one place.
 *
 * Two sweeps read this: the recorded-batch replay, whose index carries the batch's own vocabulary,
 * and the real-index sweep, whose index comes from a `.dict` on the phone. The whole value of the
 * second is that it can be read against the first, which it cannot be if the two walk different
 * grids.
 */
internal object WeightGrid {

    /** Read relative to `location`, which is held at 1f: the combiner divides by the weights'
     *  sum, so scaling all three leaves every score identical and there are only two degrees
     *  of freedom. 0f asks whether the channel earns its place at all; 2f asks what happens
     *  when it outweighs the other two together. */
    val SHAPE_WEIGHTS = listOf(0f, 0.25f, 0.5f, 1f, 2f)

    /** `0.3f` is the never-questioned starting value and sits in the middle. Switching the
     *  prior on at that weight is worth 29 points of top-1 against 10 of top-3 — so the
     *  channel that decides *which* plausible word wins is the one weighted lowest, and the
     *  range runs up to where it dominates both others and down to off. Non-negative
     *  throughout: a negative weight would put scores outside the `0f..1f` the engine assumes
     *  everywhere, and `minimumScore` compares against. */
    val PRIOR_WEIGHTS = listOf(0f, 0.15f, 0.3f, 0.6f, 1.2f, 2.4f)

    /** Thirty points over two dials. */
    val POINTS = SHAPE_WEIGHTS.flatMap { shape ->
        PRIOR_WEIGHTS.map { prior -> ScoreWeights(location = 1f, shape = shape, prior = prior) }
    }
}
