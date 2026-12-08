// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.trail

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * One pointer's spring, measured as pure maths. No Android, no canvas: everything here runs on the
 * JVM, which is the whole reason the lag ceiling below is provable at all rather than squinted at.
 */
class SpringFilterTest {
    private val density = 3f  // a typical phone; the dp assertions below are density-independent

    private fun filter(dampingRatio: Float = SpringFilter.DAMPING_RATIO) =
        SpringFilter(SpringFilter.STIFFNESS, dampingRatio)

    @Test
    fun resetPutsTheFilterExactlyOnThePointAndStopsIt() {
        val f = filter()
        f.reset(100f, 200f)
        assertEquals(100f, f.x, 0f)
        assertEquals(200f, f.y, 0f)
        // with no target movement a stopped filter does not drift
        repeat(20) { f.step(100f, 200f, 0.004f) }
        assertEquals(100f, f.x, 0.001f)
        assertEquals(200f, f.y, 0.001f)
    }

    @Test
    fun aStepTowardsANewTargetMovesPartWayNotAllTheWay() {
        val f = filter()
        f.reset(0f, 0f)
        f.step(100f, 0f, 0.004f)
        assertTrue(f.x > 0f && f.x < 100f, "one 4ms step jumped to ${f.x}")
    }

    @Test
    fun theFilterSettlesOnAHeldTargetWithinOneFifthOfASecond() {
        val f = filter()
        f.reset(0f, 0f)
        repeat(50) { f.step(100f, 50f, 0.004f) }  // 200 ms
        assertTrue(hypot(100f - f.x, 50f - f.y) < 1f, "still ${hypot(100f - f.x, 50f - f.y)}px out")
    }

    @Test
    fun theDefaultRatioReachesTheTargetSoonerThanCriticalDampingDoes() {
        fun stepsToWithinOnePixel(dampingRatio: Float): Int {
            val f = filter(dampingRatio)
            f.reset(0f, 0f)
            for (i in 1..500) {
                f.step(100f, 0f, 0.004f)
                if (abs(100f - f.x) < 1f) return i
            }
            return Int.MAX_VALUE
        }
        val quick = stepsToWithinOnePixel(SpringFilter.DAMPING_RATIO)
        val critical = stepsToWithinOnePixel(SpringFilter.CRITICAL_DAMPING_RATIO)
        assertTrue(quick < critical, "the default pair ($quick) is no quicker than critical ($critical)")
    }

    @Test
    fun criticalDampingNeverOvershoots() {
        val f = filter(SpringFilter.CRITICAL_DAMPING_RATIO)
        f.reset(0f, 0f)
        repeat(400) {
            f.step(100f, 0f, 0.004f)
            assertTrue(f.x <= 100.0001f, "overshot to ${f.x}")
        }
    }

    /** Drives a filter at a constant speed for a second and reports how far behind it ends up. */
    private fun lagDpAtSpeed(
        speedDpPerSecond: Float,
        stiffness: Float,
        dampingRatio: Float
    ): Float {
        val speedPxPerSecond = speedDpPerSecond * density
        val dt = 0.004f
        val f = SpringFilter(stiffness, dampingRatio)
        f.reset(0f, 0f)
        var target = 0f
        repeat(250) {  // 1 s
            target += speedPxPerSecond * dt
            f.step(target, 0f, dt)
        }
        return (target - f.x) / density
    }

    @Test
    fun theLagAtWordSwipeSpeedStaysUnderTwelveDp() {
        // 300 dp/s is a 150dp word swipe in half a second. 12dp is about a third of a key.
        // The lag is proportional to speed, so this dp ceiling holds at any density.
        val lagDp = lagDpAtSpeed(300f, SpringFilter.STIFFNESS, SpringFilter.DAMPING_RATIO)
        assertTrue(lagDp <= 12f, "the trail trails the finger by ${lagDp}dp")
    }

    @Test
    fun theReducedMotionPairStaysUnderTwelveDpToo() {
        // Critical damping removes the overshoot but, on its own, lags MORE: lag is 2*ratio/sqrt(k),
        // so the stiffness has to rise with the ratio or someone who switched animations off gets a
        // draggier trail than everyone else.
        val lagDp = lagDpAtSpeed(
            300f, SpringFilter.REDUCED_MOTION_STIFFNESS, SpringFilter.CRITICAL_DAMPING_RATIO
        )
        assertTrue(lagDp <= 12f, "with animations off the trail trails by ${lagDp}dp")
    }

    @Test
    fun theLagAtFlickSpeedStaysUnderHalfAKeyRow() {
        // The 12dp ceiling above is a 300dp/s figure, and lag grows with speed: a 600dp/s flick is
        // twice it. 24dp is still inside a key row, and whether it READS as lag on a two-letter
        // flick is the question the device walk asks.
        val lagDp = lagDpAtSpeed(600f, SpringFilter.STIFFNESS, SpringFilter.DAMPING_RATIO)
        assertTrue(lagDp <= 24f, "a flick trails the finger by ${lagDp}dp")
    }

    @Test
    fun aZeroLengthTimeStepChangesNothing() {
        val f = filter()
        f.reset(10f, 10f)
        f.step(500f, 500f, 0f)
        assertEquals(10f, f.x, 0f)
        assertEquals(10f, f.y, 0f)
    }

    @Test
    fun theFilterStaysFiniteOverALongFastStroke() {
        val f = filter()
        f.reset(0f, 0f)
        repeat(2000) { i -> f.step(i * 5f, (i % 7) * 20f, 0.004f) }
        assertTrue(f.x.isFinite() && f.y.isFinite(), "diverged to ${f.x}, ${f.y}")
    }
}
