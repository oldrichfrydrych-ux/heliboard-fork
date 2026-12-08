// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.trail

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The painted band, measured in pixels.
 *
 * Robolectric runs LEGACY graphics by default here, where `drawPath` is a no-op shadow and every
 * pixel stays zero — which would make every assertion below pass or fail for the wrong reason.
 * [GraphicsMode] NATIVE is what makes these real: Skia rasterises onto the bitmap and `getPixel`
 * reads back what a phone would show.
 *
 * What is worth measuring, and why it is measured here rather than looked at on the phone: that
 * the band is continuous (a stack of round-cap strokes gaps on a hard turn, a quad strip does
 * not), that its width actually follows the finger rather than only its age, that **no pixel sits
 * further than half of the 10dp ceiling from the centreline** — the band is drawn over the key
 * labels, so a width bug blanks out the row the finger crosses — and that the trail stops drawing
 * itself when the gesture is over.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RibbonTrailTest {

    private val colour = 0xFF4C6EF5.toInt()
    private val density = 2.0f          // so 1dp is exactly 2px and nothing is ambiguous
    private val linger = 900            // PREF_GESTURE_TRAIL_FADEOUT_DURATION's shipped default

    /** Half the ceiling, in px, plus a pixel and a half for antialiased edges. */
    private val maxHalfWidthPx = RibbonGeometry.WIDTH_SLOW_DP / 2f * density + 1.5f

    private fun trail() = RibbonTrail(density, linger)
    private fun bitmap() = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)

    private fun Bitmap.alphaAt(x: Int, y: Int) = Color.alpha(getPixel(x, y))
    private fun Bitmap.isPainted(x: Int, y: Int) = alphaAt(x, y) > 0

    private fun Bitmap.paintedCount(): Int {
        var n = 0
        for (y in 0 until height) for (x in 0 until width) if (isPainted(x, y)) n++
        return n
    }

    private fun Bitmap.paintedRowsIn(column: Int) = (0 until height).filter { isPainted(column, it) }

    private fun Bitmap.paintedPoints(): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()
        for (y in 0 until height) for (x in 0 until width) if (isPainted(x, y)) out.add(x to y)
        return out
    }

    /** One sample every [stepPx] along `y`, [msPerStep] apart. Returns the last sample's time. */
    private fun RibbonTrail.horizontal(
        y: Float, fromX: Int, toX: Int, stepPx: Int = 10, msPerStep: Int = 16, startMs: Int = 0
    ): Int {
        var time = startMs
        var x = fromX
        while (x <= toX) {
            addPoint(x.toFloat(), y, time)
            x += stepPx
            time += msPerStep
        }
        return time - msPerStep
    }

    // ---- nothing to draw ---------------------------------------------------

    @Test fun anEmptyTrailPaintsNothingAndAsksNotToBeCalledBack() {
        val bmp = bitmap()
        assertFalse(trail().draw(Canvas(bmp), Paint(), colour, 0))
        assertEquals(0, bmp.paintedCount())
    }

    @Test fun aSingleSampledPointPaintsNothingAndDoesNotCrash() {
        val bmp = bitmap()
        val t = trail()
        t.addPoint(200f, 150f, 0)
        t.draw(Canvas(bmp), Paint(), colour, 0)
        assertEquals(0, bmp.paintedCount(), "one sample is not a band")
    }

    @Test fun twoTrailsDoNotShareABuffer() {
        val fed = trail()
        val untouched = trail()
        fed.horizontal(150f, 50, 350)
        val bmp = bitmap()
        assertFalse(untouched.draw(Canvas(bmp), Paint(), colour, 500))
        assertEquals(0, bmp.paintedCount())
    }

    // ---- the band ----------------------------------------------------------

    @Test fun aStraightStrokePaintsAContinuousBand() {
        val t = trail()
        val last = t.horizontal(150f, 50, 350)
        val bmp = bitmap()
        assertTrue(t.draw(Canvas(bmp), Paint(), colour, last))
        for (x in 60..340) {
            assertTrue(bmp.isPainted(x, 150), "the centreline broke at x=$x")
        }
    }

    @Test fun aSlowStrokeIsWiderThanAFastOne() {
        fun bandHeightAt(msPerStep: Int): Int {
            val t = trail()
            val last = t.horizontal(150f, 50, 350, msPerStep = msPerStep)
            val bmp = bitmap()
            t.draw(Canvas(bmp), Paint(), colour, last)
            // measured at the head, where both strokes are equally fresh, so only speed differs;
            // and clear of the tail, which a slow stroke has already had trimmed away
            return bmp.paintedRowsIn(345).size
        }
        val slow = bandHeightAt(100)
        val fast = bandHeightAt(10)
        assertTrue(slow > fast, "a slow stroke measured $slow px, a fast one $fast")
    }

    @Test fun noPaintedPixelSitsFurtherThanFiveDpFromTheCentreline() {
        val t = trail()
        // the slowest stroke there is, so the band is at its ceiling
        val last = t.horizontal(150f, 50, 350, msPerStep = 400)
        val bmp = bitmap()
        t.draw(Canvas(bmp), Paint(), colour, last)
        // at the head, where the band is at full width because the sample is brand new
        val rows = bmp.paintedRowsIn(350)
        assertTrue(rows.isNotEmpty(), "nothing was painted at all")
        for (row in rows) {
            assertTrue(
                abs(row - 150) <= maxHalfWidthPx,
                "a pixel at y=$row is ${abs(row - 150)}px from the centreline, over $maxHalfWidthPx"
            )
        }
    }

    @Test fun aRightAngleTurnPaintsNoGapAndNoBulge() {
        val t = trail()
        var time = 0
        for (x in 100..200 step 10) { t.addPoint(x.toFloat(), 150f, time); time += 16 }
        for (y in 160..250 step 10) { t.addPoint(200f, y.toFloat(), time); time += 16 }
        val last = time - 16
        val bmp = bitmap()
        t.draw(Canvas(bmp), Paint(), colour, last)

        // no gap: both centrelines are painted all the way into the corner
        for (x in 110..200) assertTrue(bmp.isPainted(x, 150), "gap on the run in at x=$x")
        for (y in 150..240) assertTrue(bmp.isPainted(200, y), "gap on the run out at y=$y")

        // no bulge: nothing sits further from the path than the band's own half-width
        val halfWidth = bmp.paintedRowsIn(150).size / 2f
        assertTrue(halfWidth > 1f, "the band is too thin to measure a bulge against")
        val limit = halfWidth * 1.5f + 1.5f
        for ((x, y) in bmp.paintedPoints()) {
            val d = distanceToCorner(x.toFloat(), y.toFloat())
            assertTrue(d <= limit, "a pixel at ($x, $y) is ${"%.1f".format(d)}px out, over $limit")
        }
    }

    /** Distance to the two-segment path of [aRightAngleTurnPaintsNoGapAndNoBulge]. */
    private fun distanceToCorner(x: Float, y: Float): Float {
        val onRunIn = hypot(x - x.coerceIn(100f, 200f), y - 150f)
        val onRunOut = hypot(x - 200f, y - y.coerceIn(150f, 250f))
        return minOf(onRunIn, onRunOut)
    }

    @Test fun theBandUsesTheColourItIsGiven() {
        val t = trail()
        val last = t.horizontal(150f, 50, 350)
        val bmp = bitmap()
        t.draw(Canvas(bmp), Paint(), colour, last)
        val head = bmp.getPixel(350, 150)
        assertEquals(Color.red(colour), Color.red(head), "red channel")
        assertEquals(Color.green(colour), Color.green(head), "green channel")
        assertEquals(Color.blue(colour), Color.blue(head), "blue channel")
    }

    @Test fun theTailIsFainterThanTheHead() {
        val t = trail()
        // spread the samples across most of the linger, so the tail is genuinely old
        val last = t.horizontal(150f, 50, 350, stepPx = 10, msPerStep = 28)
        val bmp = bitmap()
        t.draw(Canvas(bmp), Paint(), colour, last)
        val tail = bmp.alphaAt(60, 150)
        val head = bmp.alphaAt(350, 150)
        assertTrue(tail > 0, "the tail was not painted at all")
        assertTrue(tail < head, "the tail's alpha was $tail, not under the head's $head")
    }

    // ---- ageing out --------------------------------------------------------

    @Test fun pointsOlderThanTheLingerAreDropped() {
        val t = trail()
        // four times the linger end to end, so most of the stroke is already expired
        val last = t.horizontal(150f, 20, 380, stepPx = 10, msPerStep = 100)
        val bmp = bitmap()
        t.draw(Canvas(bmp), Paint(), colour, last)

        assertFalse(bmp.isPainted(30, 150), "an expired sample near the start was still painted")
        assertTrue(bmp.isPainted(375, 150), "the fresh head was not painted")

        val before = t.sampleCount
        // the samples have to MOVE, or addPoint drops them as too close together and the buffer
        // stays small for the wrong reason
        repeat(400) { t.addPoint(if (it % 2 == 0) 370f else 380f, 150f, last + it * 100) }
        t.draw(Canvas(bmp), Paint(), colour, last + 400 * 100)
        assertTrue(
            t.sampleCount <= before + 20,
            "the buffer grew from $before to ${t.sampleCount} -- trimming is not freeing anything"
        )
    }

    @Test fun aTrailLeftAloneStopsAskingToBeRedrawn() {
        val t = trail()
        val last = t.horizontal(150f, 50, 350)
        val bmp = bitmap()
        assertTrue(t.draw(Canvas(bmp), Paint(), colour, last), "a fresh trail must ask again")
        assertFalse(
            t.draw(Canvas(bitmap()), Paint(), colour, last + linger + 1),
            "a trail past its linger must stop asking"
        )
    }

    @Test fun theExitLiftsTheBandUpwardsAndThenPaintsNothing() {
        val t = trail()
        val last = t.horizontal(200f, 50, 350)

        val resting = bitmap()
        t.draw(Canvas(resting), Paint(), colour, last)
        val restingTop = (0 until resting.height).first { row ->
            (0 until resting.width).any { resting.isPainted(it, row) }
        }

        t.onGestureEnd(last)

        val midExit = bitmap()
        assertTrue(t.draw(Canvas(midExit), Paint(), colour, last + RibbonGeometry.EXIT_DURATION_MS / 2))
        val midTop = (0 until midExit.height).first { row ->
            (0 until midExit.width).any { midExit.isPainted(it, row) }
        }
        assertTrue(midTop < restingTop, "mid-exit the band topped out at $midTop, not above $restingTop")

        val done = bitmap()
        assertFalse(
            t.draw(Canvas(done), Paint(), colour, last + RibbonGeometry.EXIT_DURATION_MS),
            "a finished exit must stop asking to be redrawn"
        )
        assertEquals(0, done.paintedCount(), "a finished exit must leave nothing on screen")
    }

    @Test fun clearingLeavesNothingToDraw() {
        val t = trail()
        t.horizontal(150f, 50, 350)
        t.clear()
        val bmp = bitmap()
        assertFalse(t.draw(Canvas(bmp), Paint(), colour, 0))
        assertEquals(0, bmp.paintedCount())
    }
}
