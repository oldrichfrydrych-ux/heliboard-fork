// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.trail

import helium314.keyboard.swipe.trail.RibbonGeometry.AGE_EXPONENT
import helium314.keyboard.swipe.trail.RibbonGeometry.EXIT_DURATION_MS
import helium314.keyboard.swipe.trail.RibbonGeometry.EXIT_RISE_DP
import helium314.keyboard.swipe.trail.RibbonGeometry.MIN_HALF_WIDTH_DP
import helium314.keyboard.swipe.trail.RibbonGeometry.SMOOTHING
import helium314.keyboard.swipe.trail.RibbonGeometry.TAIL_ALPHA
import helium314.keyboard.swipe.trail.RibbonGeometry.TAIL_TAPER_POINTS
import helium314.keyboard.swipe.trail.RibbonGeometry.VELOCITY_SATURATION_DP_PER_MS
import helium314.keyboard.swipe.trail.RibbonGeometry.WIDTH_FAST_DP
import helium314.keyboard.swipe.trail.RibbonGeometry.WIDTH_SLOW_DP
import helium314.keyboard.swipe.trail.RibbonGeometry.ageFactor
import helium314.keyboard.swipe.trail.RibbonGeometry.alpha
import helium314.keyboard.swipe.trail.RibbonGeometry.exitProgress
import helium314.keyboard.swipe.trail.RibbonGeometry.exitRiseDp
import helium314.keyboard.swipe.trail.RibbonGeometry.exitScale
import helium314.keyboard.swipe.trail.RibbonGeometry.halfWidthDp
import helium314.keyboard.swipe.trail.RibbonGeometry.normalX
import helium314.keyboard.swipe.trail.RibbonGeometry.normalY
import helium314.keyboard.swipe.trail.RibbonGeometry.smooth
import helium314.keyboard.swipe.trail.RibbonGeometry.speedDpPerMs
import helium314.keyboard.swipe.trail.RibbonGeometry.tailTaper
import helium314.keyboard.swipe.trail.RibbonGeometry.targetWidthDp
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every number the ribbon's shape depends on.
 *
 * These are tested apart from the painting because **none of them is visible in a screenshot.**
 * A band that looks plausible can still be built on a width that does not actually follow the
 * finger, an alpha ramp running the wrong way, or a normal that is not a unit vector — and the
 * eye will not catch any of it. Several of them also divide: by the fadeout duration, which the
 * user sets and can drag to zero, and by the gap between two samples, which Android can report
 * as zero. A `NaN` reaching the draw path paints either nothing or the whole screen.
 */
class RibbonGeometryTest {

    // ---- velocity to width -------------------------------------------------

    @Test fun aStationaryFingerGetsTheWidestBand() {
        assertEquals(WIDTH_SLOW_DP, targetWidthDp(0f), 1e-4f)
    }

    @Test fun aFingerAtOrPastSaturationGetsTheNarrowestBand() {
        assertEquals(WIDTH_FAST_DP, targetWidthDp(VELOCITY_SATURATION_DP_PER_MS), 1e-4f)
        assertEquals(WIDTH_FAST_DP, targetWidthDp(VELOCITY_SATURATION_DP_PER_MS * 10f), 1e-4f)
    }

    @Test fun widthFallsMonotonicallyWithSpeed() {
        var previous = Float.MAX_VALUE
        for (i in 0..20) {
            val speed = VELOCITY_SATURATION_DP_PER_MS * i / 20f
            val width = targetWidthDp(speed)
            assertTrue(width < previous, "width at speed $speed was $width, not below $previous")
            previous = width
        }
    }

    @Test fun noSpeedProducesABandWiderThanTheCeiling() {
        val speeds = listOf(
            -Float.MAX_VALUE, -1f, 0f, 0.01f, VELOCITY_SATURATION_DP_PER_MS, 1000f, Float.MAX_VALUE
        )
        for (speed in speeds) {
            val width = targetWidthDp(speed)
            assertTrue(width <= WIDTH_SLOW_DP, "speed $speed gave $width, over the ceiling")
            assertTrue(width >= WIDTH_FAST_DP, "speed $speed gave $width, under the floor")
        }
    }

    @Test fun twoSamplesAtTheSameInstantGiveAFiniteSpeed() {
        val speed = speedDpPerMs(5f, 0)
        assertTrue(speed.isFinite(), "speed over a zero gap was $speed")
    }

    @Test fun smoothingMovesTowardsTheTargetWithoutOvershooting() {
        // one step covers SMOOTHING of the gap, and never passes the target
        assertEquals(4f + 6f * SMOOTHING, smooth(4f, 10f), 1e-4f)
        assertEquals(10f - 6f * SMOOTHING, smooth(10f, 4f), 1e-4f)
        assertEquals(7f, smooth(7f, 7f), 1e-4f)
        var current = 0f
        repeat(200) { current = smooth(current, WIDTH_SLOW_DP) }
        assertEquals(WIDTH_SLOW_DP, current, 1e-3f)
    }

    // ---- age to width and alpha --------------------------------------------

    @Test fun aZeroLingerDoesNotDivideByZero() {
        assertTrue(ageFactor(0, 0).isFinite(), "ageFactor(0, 0) was ${ageFactor(0, 0)}")
        assertTrue(ageFactor(50, 0).isFinite(), "ageFactor(50, 0) was ${ageFactor(50, 0)}")
        assertEquals(0f, ageFactor(50, 0), 1e-4f)
    }

    @Test fun ageFactorIsOneWhenFreshAndZeroWhenExpired() {
        assertEquals(1f, ageFactor(0, 900), 1e-4f)
        assertEquals(0f, ageFactor(900, 900), 1e-4f)
        assertEquals(0f, ageFactor(2000, 900), 1e-4f)
        assertEquals(0.5f, ageFactor(450, 900), 1e-4f)
    }

    @Test fun theTailTapersToAPointAndTheBodyDoesNot() {
        assertTrue(tailTaper(0) < tailTaper(TAIL_TAPER_POINTS), "the tail is not narrower")
        assertEquals(1f, tailTaper(TAIL_TAPER_POINTS), 1e-4f)
        assertEquals(1f, tailTaper(TAIL_TAPER_POINTS * 5), 1e-4f)
    }

    @Test fun halfWidthNeverFallsBelowTheVisibleMinimum() {
        assertEquals(MIN_HALF_WIDTH_DP, halfWidthDp(0f, 0f, 0f), 1e-4f)
        assertEquals(MIN_HALF_WIDTH_DP, halfWidthDp(WIDTH_SLOW_DP, 0f, 1f), 1e-4f)
        // a fresh point at full taper is half the band's width, and that is the ceiling's half
        assertEquals(WIDTH_SLOW_DP / 2f, halfWidthDp(WIDTH_SLOW_DP, 1f, 1f), 1e-4f)
    }

    @Test fun ageThinsTheBandButHoldsItsWidthForMostOfItsLife() {
        // the point of AGE_EXPONENT below 1: at half-life the band is still well over half-width
        val half = halfWidthDp(WIDTH_SLOW_DP, 0.5f, 1f)
        val full = halfWidthDp(WIDTH_SLOW_DP, 1f, 1f)
        assertTrue(AGE_EXPONENT < 1f, "AGE_EXPONENT must be below 1 for this to hold")
        assertTrue(half > full * 0.5f, "at half-life the band was $half, not over ${full * 0.5f}")
        assertTrue(half < full, "at half-life the band was $half, not under $full")
    }

    @Test fun alphaRunsFromTheTailValueToOpaque() {
        assertEquals(TAIL_ALPHA, alpha(0f))
        assertEquals(255, alpha(1f))
        assertTrue(alpha(0.5f) in (TAIL_ALPHA + 1)..254, "mid alpha was ${alpha(0.5f)}")
    }

    // ---- normals -----------------------------------------------------------

    @Test fun theNormalOfAStraightRunIsPerpendicularToIt() {
        assertEquals(0f, normalX(0f, 0f, 10f, 0f), 1e-4f)
        assertEquals(1f, kotlin.math.abs(normalY(0f, 0f, 10f, 0f)), 1e-4f)
    }

    @Test fun theNormalIsAUnitVectorOnADiagonal() {
        val length = hypot(normalX(0f, 0f, 7f, 7f), normalY(0f, 0f, 7f, 7f))
        assertEquals(1f, length, 1e-4f)
    }

    @Test fun aZeroLengthSegmentStillYieldsAUsableNormal() {
        val nx = normalX(5f, 5f, 5f, 5f)
        val ny = normalY(5f, 5f, 5f, 5f)
        assertTrue(nx.isFinite() && ny.isFinite(), "zero-length segment gave ($nx, $ny)")
        assertEquals(1f, hypot(nx, ny), 1e-4f, "a degenerate normal would collapse the band")
    }

    // ---- the exit ----------------------------------------------------------

    @Test fun exitProgressRunsFromZeroToOneAndClamps() {
        assertEquals(0f, exitProgress(0), 1e-4f)
        assertEquals(1f, exitProgress(EXIT_DURATION_MS), 1e-4f)
        assertEquals(0f, exitProgress(-5), 1e-4f)
        assertEquals(1f, exitProgress(10_000), 1e-4f)
    }

    @Test fun exitRiseEasesOutRatherThanRunningLinear() {
        assertEquals(0f, exitRiseDp(0f), 1e-4f)
        assertEquals(EXIT_RISE_DP, exitRiseDp(1f), 1e-4f)
        assertTrue(
            exitRiseDp(0.5f) > EXIT_RISE_DP * 0.5f,
            "halfway the rise was ${exitRiseDp(0.5f)}, which is linear or slower"
        )
    }

    @Test fun exitScaleShrinksTheBandToNothing() {
        assertEquals(1f, exitScale(0f), 1e-4f)
        assertEquals(0f, exitScale(1f), 1e-4f)
        assertTrue(exitScale(0.5f) in 0f..1f, "mid scale was ${exitScale(0.5f)}")
    }
}
