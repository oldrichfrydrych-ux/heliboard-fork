// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Turning a raw finger path into something comparable.
 *
 * Resampling is by arc length rather than by time on purpose: two people tracing the same word,
 * one slowly and one fast, must produce the same sampled shape, or the shape channel is measuring
 * how fast somebody swipes.
 */
class SwipePathTest {
    private fun line(n: Int) = (0 until n).map { SwipePoint(it * 10f, 0f, it * 10) }

    @Test fun resamplingGivesTheRequestedCount() {
        assertEquals(64, SwipePath.resample(line(7), 64).size)
    }

    @Test fun resamplingKeepsTheEndpoints() {
        val out = SwipePath.resample(line(7), 64)
        assertEquals(0f, out.first().x)
        assertEquals(60f, out.last().x)
    }

    /** Equal spacing by distance, not by time: a slow start must not get more samples. */
    @Test fun resamplingIsUniformByArcLength() {
        val out = SwipePath.resample(listOf(
            SwipePoint(0f, 0f, 0), SwipePoint(10f, 0f, 500), SwipePoint(30f, 0f, 520)
        ), 4)
        assertEquals(listOf(0f, 10f, 20f, 30f), out.map { it.x })
    }

    /** Review Focus: a tap is not a gesture. */
    @Test fun aPathWithOneOrNoPointsResamplesToNothing() {
        assertTrue(SwipePath.resample(line(1), 64).isEmpty())
        assertTrue(SwipePath.resample(emptyList(), 64).isEmpty())
    }

    @Test fun arcLengthIsTheSumOfSegments() {
        assertEquals(60f, SwipePath.arcLength(line(7)))
    }
}
