// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The same single-pointer rule the replay harness needed, now on the live path.
 *
 * The keyboard tracks a gesture in flat arrays that interleave every pointer that was down. Mapping
 * all of them turns two fingers into a zigzag across the keyboard — the recorded gesture set this
 * decoder was built against contains exactly that, and the harness had the bug until it was fixed
 * there too.
 */
class GesturePointsTest {

    @Test fun oneFingersPathIsTakenAsItIs() {
        val points = GesturePoints.pointsFrom(
            xs = intArrayOf(5, 15, 25), ys = intArrayOf(5, 5, 5),
            times = intArrayOf(0, 50, 100), pointerIds = intArrayOf(0, 0, 0), size = 3,
        )
        assertEquals(listOf(5f, 15f, 25f), points.map { it.x })
        assertEquals(listOf(0, 50, 100), points.map { it.millis })
    }

    @Test fun asecondFingerIsIgnored() {
        val points = GesturePoints.pointsFrom(
            xs = intArrayOf(5, 300, 15, 310, 25),
            ys = intArrayOf(5, 90, 5, 95, 5),
            times = intArrayOf(0, 5, 50, 55, 100),
            pointerIds = intArrayOf(0, 1, 0, 1, 0),
            size = 5,
        )
        assertEquals(listOf(5f, 15f, 25f), points.map { it.x })
    }

    /** Whichever pointer started the gesture owns it, even if its id is not zero — a second finger
     *  lifted and put down again does not renumber from zero. */
    @Test fun theGestureBelongsToWhicheverPointerStartedIt() {
        val points = GesturePoints.pointsFrom(
            xs = intArrayOf(5, 300, 15), ys = intArrayOf(5, 90, 5),
            times = intArrayOf(0, 5, 50), pointerIds = intArrayOf(2, 1, 2), size = 3,
        )
        assertEquals(listOf(5f, 15f), points.map { it.x })
    }

    /** The arrays are reused buffers, longer than the gesture: only the first [size] entries are
     *  this gesture's, and reading past them would decode stale points from the last one. */
    @Test fun onlyTheLiveEntriesOfTheBufferAreRead() {
        val points = GesturePoints.pointsFrom(
            xs = intArrayOf(5, 15, 999, 999), ys = intArrayOf(5, 5, 999, 999),
            times = intArrayOf(0, 50, 999, 999), pointerIds = intArrayOf(0, 0, 0, 0), size = 2,
        )
        assertEquals(listOf(5f, 15f), points.map { it.x })
    }

    @Test fun aSizeBeyondTheArraysIsClampedRatherThanThrowing() {
        val points = GesturePoints.pointsFrom(
            xs = intArrayOf(5), ys = intArrayOf(5),
            times = intArrayOf(0), pointerIds = intArrayOf(0), size = 99,
        )
        assertEquals(1, points.size)
    }

    @Test fun anEmptyGestureGivesNoPoints() {
        assertTrue(
            GesturePoints.pointsFrom(IntArray(0), IntArray(0), IntArray(0), IntArray(0), 0).isEmpty()
        )
    }
}
