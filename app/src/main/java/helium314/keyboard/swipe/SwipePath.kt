// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.math.hypot
import kotlin.math.sqrt

/** One sampled point of a gesture. [millis] is relative to the gesture's start. */
data class SwipePoint(val x: Float, val y: Float, val millis: Int)

/**
 * Path geometry: everything the decoder needs from a finger's movement before any word is
 * considered.
 *
 * Resampling is **by arc length, not by time**. The same word traced slowly and quickly must give
 * the same sampled shape, or the shape channel ends up measuring how fast somebody swipes.
 */
object SwipePath {
    /** How many points every path and every ideal word path is reduced to before comparison.
     *  A starting value: the baseline measurement is what makes it answerable. */
    const val SAMPLE_COUNT = 64

    /** The total distance travelled along [points]. */
    fun arcLength(points: List<SwipePoint>): Float {
        var total = 0f
        for (i in 1..points.lastIndex) {
            total += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
        }
        return total
    }

    /**
     * [points] reduced to exactly [count] points spaced equally by distance, keeping both ends.
     *
     * Empty for anything that is not a path: fewer than two points, or a path of zero length —
     * a tap, or a finger that never moved. The decoder relies on that to say nothing rather than
     * guess.
     */
    fun resample(points: List<SwipePoint>, count: Int): List<SwipePoint> {
        if (points.size < 2 || count < 2) return emptyList()
        val total = arcLength(points)
        if (total <= 0f) return emptyList()

        val step = total / (count - 1)
        val out = ArrayList<SwipePoint>(count)
        out.add(points.first())
        var segment = 1
        var walked = 0f // distance consumed up to the start of `segment`
        for (i in 1 until count - 1) {
            val target = i * step
            while (segment < points.lastIndex) {
                val from = points[segment - 1]
                val to = points[segment]
                val length = hypot(to.x - from.x, to.y - from.y)
                if (walked + length >= target || segment == points.lastIndex) break
                walked += length
                segment++
            }
            val from = points[segment - 1]
            val to = points[segment]
            val length = hypot(to.x - from.x, to.y - from.y)
            val t = if (length <= 0f) 0f else ((target - walked) / length).coerceIn(0f, 1f)
            out.add(SwipePoint(
                x = from.x + (to.x - from.x) * t,
                y = from.y + (to.y - from.y) * t,
                millis = (from.millis + (to.millis - from.millis) * t).toInt(),
            ))
        }
        out.add(points.last())
        return out
    }

    /**
     * [resample] over flat arrays, writing into [dstX] and [dstY] and allocating nothing.
     *
     * The same walk, the same arc-length spacing, the same ends kept — only the containers differ.
     * It exists because the decoder resamples a candidate's key centres **once per word**, and at a
     * hundred thousand words a decode the `SwipePoint` objects that costs are most of the time
     * ART spends on a gesture. `millis` is dropped: an ideal path has no timing to interpolate.
     *
     * Returns false for anything that is not a path, exactly as [resample] returns empty.
     */
    fun resampleInto(
        srcX: FloatArray,
        srcY: FloatArray,
        srcCount: Int,
        dstX: FloatArray,
        dstY: FloatArray,
        count: Int,
    ): Boolean {
        if (srcCount < 2 || count < 2 || dstX.size < count || dstY.size < count) return false
        var total = 0f
        for (i in 1 until srcCount) {
            total += distance(srcX[i] - srcX[i - 1], srcY[i] - srcY[i - 1])
        }
        if (total <= 0f) return false

        val step = total / (count - 1)
        dstX[0] = srcX[0]
        dstY[0] = srcY[0]
        var segment = 1
        var walked = 0f
        for (i in 1 until count - 1) {
            val target = i * step
            while (segment < srcCount - 1) {
                val length = distance(srcX[segment] - srcX[segment - 1], srcY[segment] - srcY[segment - 1])
                if (walked + length >= target) break
                walked += length
                segment++
            }
            val fromX = srcX[segment - 1]
            val fromY = srcY[segment - 1]
            val length = distance(srcX[segment] - fromX, srcY[segment] - fromY)
            val t = if (length <= 0f) 0f else ((target - walked) / length).coerceIn(0f, 1f)
            dstX[i] = fromX + (srcX[segment] - fromX) * t
            dstY[i] = fromY + (srcY[segment] - fromY) * t
        }
        dstX[count - 1] = srcX[srcCount - 1]
        dstY[count - 1] = srcY[srcCount - 1]
        return true
    }

    /** `hypot` widens to double and calls a correctly-rounded libm routine ART does not
     *  intrinsify. Screen coordinates cannot overflow a float square, so the guard it buys is
     *  worth nothing here and the accuracy it buys is below a pixel. */
    internal fun distance(dx: Float, dy: Float): Float = sqrt(dx * dx + dy * dy)
}
