// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.trail

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The per-pointer bookkeeping, measured without a keyboard. Two fingers, a finger that starts a
 * second word, a half-second stall and a duplicate event are all things the phone does and that no
 * amount of looking at the screen would settle; they are settled here instead.
 */
class SpringTrailSmootherTest {
    private data class Pt(val pointerId: Int, val x: Int, val y: Int, val t: Int)

    private class Recorder : SmoothedPointSink {
        val points = mutableListOf<Pt>()
        override fun onSmoothedPoint(pointerId: Int, xPx: Int, yPx: Int, elapsedMs: Int) {
            points.add(Pt(pointerId, xPx, yPx, elapsedMs))
        }

        fun of(pointerId: Int) = points.filter { it.pointerId == pointerId }
    }

    private fun smoother() =
        SpringTrailSmoother(SpringFilter.STIFFNESS, SpringFilter.DAMPING_RATIO)

    @Test
    fun theDownPointIsEmittedExactlyAsGiven() {
        val r = Recorder()
        smoother().onDown(0, 120, 340, 0, r)
        assertEquals(listOf(Pt(0, 120, 340, 0)), r.points)
    }

    @Test
    fun aMoveEmitsSeveralPointsAlongTheWayNotJustTheDestination() {
        val r = Recorder()
        val s = smoother()
        s.onDown(0, 0, 0, 0, r)
        s.onMove(0, 100, 0, 16, r)
        val moved = r.of(0).drop(1)
        assertEquals(4, moved.size, "16ms at 4ms steps should be four substeps")
        assertTrue(moved.first().x < moved.last().x, "the substeps do not advance")
        assertTrue(moved.last().x < 100, "reached the raw point with no smoothing at all")
        assertEquals(16, moved.last().t)
        assertTrue(moved.first().t in 1..15, "elapsed time not interpolated: ${moved.first().t}")
    }

    @Test
    fun aLongGapBetweenEventsStaysBoundedAndCatchesUp() {
        val r = Recorder()
        val s = smoother()
        s.onDown(0, 0, 0, 0, r)
        s.onMove(0, 400, 0, 500, r)          // half a second with no events at all
        val afterGap = r.of(0).drop(1)
        assertTrue(afterGap.size <= 16, "a 500ms gap emitted ${afterGap.size} points")
        assertTrue(afterGap.last().x in 1..400, "diverged to ${afterGap.last().x}")
        // the following ordinary events bring it back onto the finger
        var t = 500
        repeat(20) { t += 16; s.onMove(0, 400, 0, t, r) }
        assertTrue(abs(400 - r.of(0).last().x) <= 2, "never caught up: ${r.of(0).last().x}")
    }

    @Test
    fun twoPointersDoNotDisturbEachOther() {
        val r = Recorder()
        val s = smoother()
        s.onDown(0, 0, 0, 0, r)
        s.onDown(1, 600, 0, 0, r)
        var t = 0
        repeat(20) {
            t += 16
            s.onMove(0, 100, 0, t, r)
            s.onMove(1, 500, 0, t, r)
        }
        assertTrue(r.of(0).last().x in 90..110, "pointer 0 pulled to ${r.of(0).last().x}")
        assertTrue(r.of(1).last().x in 490..510, "pointer 1 pulled to ${r.of(1).last().x}")
    }

    @Test
    fun aNewGestureOnTheSamePointerRestartsAtItsDownPoint() {
        val r = Recorder()
        val s = smoother()
        s.onDown(0, 0, 0, 0, r)
        var t = 0
        repeat(10) { t += 16; s.onMove(0, 100, 0, t, r) }
        s.onDown(0, 700, 400, 0, r)
        assertEquals(Pt(0, 700, 400, 0), r.points.last())
        s.onMove(0, 710, 400, 16, r)
        // nothing is drawn back near where the previous gesture was
        val secondGesture = r.of(0).drop(r.of(0).indexOfLast { it.x == 700 })
        assertTrue(secondGesture.all { it.x > 600 }, "the new gesture drew back towards the old one")
    }

    @Test
    fun aZeroLengthStepEmitsNothingNew() {
        val r = Recorder()
        val s = smoother()
        s.onDown(0, 50, 50, 7, r)
        s.onMove(0, 50, 50, 7, r)
        assertEquals(1, r.points.size, "a same-millisecond duplicate emitted ${r.points.size}")
    }

    @Test
    fun aFreshCoordinateInTheSameMillisecondIsStillChased() {
        // A MotionEvent carrying historical points is replayed through the preview with the
        // tracker's *previous* coordinate and the current clock, so the real event that follows
        // arrives in the same millisecond with the new position. Dropping it would leave the spring
        // chasing a place the finger has already left, one whole event behind, on exactly the fast
        // swipes where events get batched.
        val r = Recorder()
        val s = smoother()
        s.onDown(0, 0, 0, 0, r)
        s.onMove(0, 50, 0, 16, r)
        val afterHistorical = r.of(0).last().x
        s.onMove(0, 200, 0, 16, r)
        assertTrue(
            r.of(0).last().x > afterHistorical,
            "the fresh coordinate was dropped: still at ${r.of(0).last().x}"
        )
    }

    @Test
    fun aMoveWithNoPrecedingDownIsIgnored() {
        val r = Recorder()
        smoother().onMove(3, 10, 10, 16, r)
        assertTrue(r.points.isEmpty())
    }

    @Test
    fun forgetAllDropsEveryPointersState() {
        val r = Recorder()
        val s = smoother()
        s.onDown(0, 0, 0, 0, r)
        s.forgetAll()
        r.points.clear()
        s.onMove(0, 100, 0, 16, r)
        assertTrue(r.points.isEmpty(), "state survived forgetAll")
    }
}
