// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.trail

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import helium314.keyboard.latin.common.ResizableIntArray
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One finger's ribbon: the samples it has left, and how to paint them.
 *
 * The band is a **quad strip**, not a stack of round-cap strokes. Each pair of samples becomes a
 * four-cornered path whose corners sit on the offset edges, so neighbouring quads share an edge
 * exactly: no gap and no corner bulge where the finger turns hard, which is what a stack of
 * strokes gives you. The whole band is recomputed every frame, which is why there is no offscreen
 * accumulation bitmap here — and so none of the crop that upstream's trail is confined to.
 *
 * Widths are derived in [draw] rather than stored per sample. Recomputing the velocity smoothing
 * over at most a few hundred points costs nothing next to the rasterising, and it keeps the buffers
 * down to what upstream already records: x, y, and an event time.
 *
 * This class knows nothing about `PointerTracker`, settings or styleable attributes — the caller
 * supplies the density, the linger, the colour and the clock. That is what lets it be measured in
 * pixels on the JVM instead of squinted at on a phone.
 */
class RibbonTrail(private val densityDpToPx: Float, private val lingerMs: Int) {

    private val xs = ResizableIntArray(CAPACITY)
    private val ys = ResizableIntArray(CAPACITY)
    private val times = ResizableIntArray(CAPACITY)

    private var exitStartMs = NOT_EXITING

    // reused between frames; the draw path allocates nothing
    private var halfWidthsPx = FloatArray(CAPACITY)
    private var normalXs = FloatArray(CAPACITY)
    private var normalYs = FloatArray(CAPACITY)
    private var ageFactors = FloatArray(CAPACITY)
    private val quad = Path()
    private val liftEdge = Path()

    /**
     * How many samples the band is currently built from. Module-visible so that the trimming can
     * be measured: unbounded growth over a long slow gesture is invisible from the painted output.
     */
    internal val sampleCount: Int get() = times.getLength()

    /** Ignored once the finger has left, so the exit animation runs on a fixed set of samples. */
    fun addPoint(xPx: Float, yPx: Float, timeMs: Int) {
        if (exitStartMs != NOT_EXITING) return
        val n = times.getLength()
        if (n > 0) {
            val dX = xPx - xs.get(n - 1)
            val dY = yPx - ys.get(n - 1)
            if (hypot(dX, dY) < MIN_SAMPLE_PX) return
        }
        xs.add(xPx.roundToInt())
        ys.add(yPx.roundToInt())
        times.add(timeMs)
    }

    /** The finger left. The band now lifts away over [RibbonGeometry.EXIT_DURATION_MS]. */
    fun onGestureEnd(timeMs: Int) {
        if (exitStartMs == NOT_EXITING) exitStartMs = timeMs
    }

    fun clear() {
        xs.setLength(0)
        ys.setLength(0)
        times.setLength(0)
        exitStartMs = NOT_EXITING
    }

    /** @return true while the trail still has something to draw, i.e. the caller must come back. */
    fun draw(canvas: Canvas, paint: Paint, colour: Int, nowMs: Int): Boolean {
        val exiting = exitStartMs != NOT_EXITING
        val exitProgress = if (exiting) RibbonGeometry.exitProgress(nowMs - exitStartMs) else 0f
        if (exiting && exitProgress >= 1f) {
            clear()
            return false
        }
        dropExpired(nowMs)
        val n = times.getLength()
        if (n == 0) return false
        // a single sample is a dot, not a band: there is no segment to offset a normal from
        if (n >= 2) paintBand(canvas, paint, colour, nowMs, exitProgress)
        return true
    }

    /**
     * Drops samples older than the linger from the front, so memory is bounded by how long the
     * band lives and not by how far the finger travelled.
     */
    private fun dropExpired(nowMs: Int) {
        val n = times.getLength()
        var expired = 0
        while (expired < n && nowMs - times.get(expired) > lingerMs) expired++
        if (expired > 0) {
            xs.shift(expired)
            ys.shift(expired)
            times.shift(expired)
        }
    }

    private fun paintBand(
        canvas: Canvas, paint: Paint, colour: Int, nowMs: Int, exitProgress: Float
    ) {
        val n = times.getLength()
        growScratch(n)
        val x = xs.getPrimitiveArray()
        val y = ys.getPrimitiveArray()
        val t = times.getPrimitiveArray()

        val risePx = if (exitProgress > 0f) RibbonGeometry.exitRiseDp(exitProgress) * densityDpToPx else 0f
        // One number for the whole lift. It thins the band, dims it, and thins the lift line
        // together, so the ribbon goes out as it goes up rather than being cut off at full
        // strength in a single frame — which is the last thing seen of every committed swipe.
        val exitScale = if (exitProgress > 0f) RibbonGeometry.exitScale(exitProgress) else 1f

        var widthDp = RibbonGeometry.WIDTH_SLOW_DP
        for (i in 0 until n) {
            if (i > 0) {
                val distancePx = hypot((x[i] - x[i - 1]).toFloat(), (y[i] - y[i - 1]).toFloat())
                val speed = RibbonGeometry.speedDpPerMs(distancePx / densityDpToPx, t[i] - t[i - 1])
                widthDp = RibbonGeometry.smooth(widthDp, RibbonGeometry.targetWidthDp(speed))
            }
            val age = RibbonGeometry.ageFactor(nowMs - t[i], lingerMs)
            ageFactors[i] = age
            halfWidthsPx[i] =
                RibbonGeometry.halfWidthDp(widthDp, age, RibbonGeometry.tailTaper(i)) *
                    densityDpToPx * exitScale
            // the normal comes from the neighbours, not from one segment, so the offset edges meet
            val before = max(0, i - 1)
            val after = min(n - 1, i + 1)
            val aX = x[before].toFloat()
            val aY = y[before].toFloat()
            val bX = x[after].toFloat()
            val bY = y[after].toFloat()
            normalXs[i] = RibbonGeometry.normalX(aX, aY, bX, bY)
            normalYs[i] = RibbonGeometry.normalY(aX, aY, bX, bY)
        }

        paint.color = colour
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        for (i in 1 until n) {
            val aX = x[i - 1].toFloat()
            val aY = y[i - 1] - risePx
            val bX = x[i].toFloat()
            val bY = y[i] - risePx
            val aHalf = halfWidthsPx[i - 1]
            val bHalf = halfWidthsPx[i]
            quad.reset()
            quad.moveTo(aX + normalXs[i - 1] * aHalf, aY + normalYs[i - 1] * aHalf)
            quad.lineTo(bX + normalXs[i] * bHalf, bY + normalYs[i] * bHalf)
            quad.lineTo(bX - normalXs[i] * bHalf, bY - normalYs[i] * bHalf)
            quad.lineTo(aX - normalXs[i - 1] * aHalf, aY - normalYs[i - 1] * aHalf)
            quad.close()
            val meanAge = (ageFactors[i - 1] + ageFactors[i]) / 2f
            paint.alpha = fade(RibbonGeometry.alpha(meanAge), exitScale)
            canvas.drawPath(quad, paint)
        }

        // a round head, so the band leads with a tip rather than a cut-off rectangle
        paint.alpha = fade(RibbonGeometry.alpha(ageFactors[n - 1]), exitScale)
        canvas.drawCircle(
            x[n - 1].toFloat(), y[n - 1] - risePx,
            max(HEAD_FLOOR_PX * exitScale, halfWidthsPx[n - 1]), paint
        )

        // a thin lift along one edge, so the band reads as a ribbon rather than as a filled shape
        liftEdge.reset()
        for (i in 0 until n) {
            val edgeX = x[i] + normalXs[i] * halfWidthsPx[i] * LIFT_INSET
            val edgeY = y[i] - risePx + normalYs[i] * halfWidthsPx[i] * LIFT_INSET
            if (i == 0) liftEdge.moveTo(edgeX, edgeY) else liftEdge.lineTo(edgeX, edgeY)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = LIFT_WIDTH_DP * densityDpToPx * exitScale
        paint.strokeJoin = Paint.Join.ROUND
        paint.alpha = fade(LIFT_ALPHA, exitScale)
        canvas.drawPath(liftEdge, paint)
        paint.style = Paint.Style.FILL
    }

    /**
     * Dims an alpha by how far the lift has run. Left exactly alone while the finger is down, so
     * the ordinary band keeps the alpha [RibbonGeometry.alpha] decided from the sample's age.
     */
    private fun fade(alpha: Int, exitScale: Float): Int =
        if (exitScale >= 1f) alpha else (alpha * exitScale).roundToInt().coerceIn(0, 255)

    private fun growScratch(n: Int) {
        if (halfWidthsPx.size >= n) return
        val size = n * 2
        halfWidthsPx = FloatArray(size)
        normalXs = FloatArray(size)
        normalYs = FloatArray(size)
        ageFactors = FloatArray(size)
    }

    private companion object {
        /** Matches `GestureStrokeDrawingPoints.PREVIEW_CAPACITY`, so a normal gesture never grows. */
        const val CAPACITY = 256

        /** The prototype's threshold: closer than this and the sample says nothing new. */
        const val MIN_SAMPLE_PX = 0.6f

        const val NOT_EXITING = Int.MIN_VALUE

        /**
         * The head never shrinks below this while the finger is down, so a band that has thinned
         * to nothing still shows where the finger is. Scaled away during the lift.
         */
        const val HEAD_FLOOR_PX = 0.5f

        /** How far in from the edge the lift runs, as a fraction of the half-width. */
        const val LIFT_INSET = 0.62f
        const val LIFT_WIDTH_DP = 0.6f
        const val LIFT_ALPHA = 77
    }
}
