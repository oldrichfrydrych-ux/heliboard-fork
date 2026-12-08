// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.trail

import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The shape of the swipe ribbon, as numbers.
 *
 * Upstream's gesture trail sets its width from the age of a point and nothing else, so it reads as
 * a flat line that thins only as it dies. The ribbon's width follows **how fast the finger is
 * moving** — slow and deliberate is wide, a fast flick is narrow — and age only fades it out.
 *
 * Everything here is pure: dp in, dp out, no Android types, no state, no allocation. That is
 * deliberate. These numbers decide the whole look and not one of them is visible in a screenshot,
 * so they are tested on the JVM rather than squinted at on a phone. The painting that consumes
 * them lives in [RibbonTrail].
 *
 * Several of these divide, by values that can legitimately be zero: the fadeout duration is a user
 * setting that can be dragged to its minimum, and two touch samples can carry the same event time.
 * Every such divisor is floored here, because a `NaN` reaching the draw path paints either nothing
 * at all or a band across the whole screen.
 */
object RibbonGeometry {

    /**
     * The widest the band ever gets, at half of which no painted pixel may sit further from the
     * centreline. Equal to upstream's `config_gesture_trail_start_width` on purpose: the ribbon is
     * drawn over the key labels, so a band wider than today's trail would blank out the row it
     * crosses.
     */
    const val WIDTH_SLOW_DP = 10.0f

    /** The width of a flick at or past [VELOCITY_SATURATION_DP_PER_MS]. */
    const val WIDTH_FAST_DP = 3.5f

    /** Past this speed the band stops getting any narrower. */
    const val VELOCITY_SATURATION_DP_PER_MS = 0.8f

    /** How much of the gap to the target width one sample closes. Lower is smoother and laggier. */
    const val SMOOTHING = 0.22f

    /**
     * Below 1 so the band holds most of its width for most of its life and then gives way quickly,
     * rather than thinning evenly from the moment it is drawn.
     */
    const val AGE_EXPONENT = 0.7f

    /** Over how many of the oldest points the band tapers to its tip. */
    const val TAIL_TAPER_POINTS = 20

    /** How faint the oldest end of the band is. The head is opaque. */
    const val TAIL_ALPHA = 40

    /** Below this the band would vanish between pixels rather than taper. */
    const val MIN_HALF_WIDTH_DP = 0.35f

    /** How long the band takes to lift away once the finger leaves. */
    const val EXIT_DURATION_MS = 220

    /** How far it lifts. Lower this if the device walk shows the top of the lift is clipped. */
    const val EXIT_RISE_DP = 28.0f

    /** Floors the gap at 1ms: Android can report two samples with the same event time. */
    fun speedDpPerMs(distanceDp: Float, elapsedMs: Int): Float =
        distanceDp / elapsedMs.coerceAtLeast(1)

    /**
     * Slow to wide, fast to narrow, linearly over `0..`[VELOCITY_SATURATION_DP_PER_MS]. The input
     * is clamped before it is used, so [WIDTH_SLOW_DP] holds as a ceiling for a negative or absurd
     * speed as much as for a stationary finger.
     */
    fun targetWidthDp(speedDpPerMs: Float): Float {
        val t = (speedDpPerMs / VELOCITY_SATURATION_DP_PER_MS).coerceIn(0f, 1f)
        return WIDTH_SLOW_DP + (WIDTH_FAST_DP - WIDTH_SLOW_DP) * t
    }

    /** One low-pass step towards [targetDp], so a single jittery sample cannot spike the band. */
    fun smooth(currentDp: Float, targetDp: Float): Float =
        currentDp + (targetDp - currentDp) * SMOOTHING

    /** 1 when the point is fresh, 0 once it has outlived [lingerMs], which is floored at 1ms. */
    fun ageFactor(elapsedMs: Int, lingerMs: Int): Float =
        (1f - elapsedMs.toFloat() / lingerMs.coerceAtLeast(1)).coerceIn(0f, 1f)

    /** The prototype's `tip`: the oldest point is at 0.42 and the body reaches full width. */
    fun tailTaper(indexFromTail: Int): Float =
        (0.42f + indexFromTail / TAIL_TAPER_POINTS.toFloat()).coerceAtMost(1f)

    fun halfWidthDp(smoothedWidthDp: Float, ageFactor: Float, tailTaper: Float): Float =
        (smoothedWidthDp * ageFactor.pow(AGE_EXPONENT) * tailTaper / 2f)
            .coerceAtLeast(MIN_HALF_WIDTH_DP)

    fun alpha(ageFactor: Float): Int =
        (TAIL_ALPHA + (255 - TAIL_ALPHA) * ageFactor.coerceIn(0f, 1f)).roundToInt()

    /**
     * The x of the unit normal to `a -> b`, split from [normalY] so the draw path allocates no
     * pair. A zero-length segment — two samples at the same place — falls back to a fixed
     * perpendicular rather than to `(0, 0)`, which would collapse that quad to a hairline.
     */
    fun normalX(aX: Float, aY: Float, bX: Float, bY: Float): Float {
        val dY = bY - aY
        val length = hypot(bX - aX, dY)
        return if (length == 0f) 0f else -dY / length
    }

    /** The y of the unit normal to `a -> b`. See [normalX]. */
    fun normalY(aX: Float, aY: Float, bX: Float, bY: Float): Float {
        val dX = bX - aX
        val length = hypot(dX, bY - aY)
        return if (length == 0f) 1f else dX / length
    }

    fun exitProgress(elapsedSinceEndMs: Int): Float =
        (elapsedSinceEndMs.toFloat() / EXIT_DURATION_MS).coerceIn(0f, 1f)

    /** Eased out, so the band leaves quickly and settles, rather than sliding at a constant rate. */
    fun exitRiseDp(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return EXIT_RISE_DP * (1f - (1f - p).pow(3))
    }

    fun exitScale(progress: Float): Float = 1f - progress.coerceIn(0f, 1f)
}
