// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.math.sqrt

/**
 * The buffers one gesture's scoring reuses for every candidate word.
 *
 * **Why this exists.** Measured on the phone, scoring was 77 % of a median decode and 80 % of the
 * p95, at 66 µs per candidate — and almost none of that was arithmetic. Each candidate built a
 * fresh 64-point ideal path, and the shape channel normalised *both* paths into
 * `List<Pair<Float, Float>>`, boxing every coordinate and redoing the gesture's own normalisation
 * once per word in the index. About five hundred allocations per candidate, a quarter of a million
 * per decode.
 *
 * So the work splits in two. What belongs to the **gesture** — resampling, and the normalised form
 * the shape channel compares against — is done once, in [prepare]. What belongs to a **candidate**
 * is written into these same arrays again for each one. Nothing is allocated per word.
 *
 * Not thread-safe, and deliberately so: it is mutable scratch space. One decoder, one workspace,
 * one gesture at a time.
 */
class ScoreWorkspace {

    /** How many points the prepared gesture has. Zero until [prepare] succeeds. */
    var count: Int = 0
        private set

    // The gesture: as sampled, and normalised for the shape channel.
    private var pathX = FloatArray(SwipePath.SAMPLE_COUNT)
    private var pathY = FloatArray(SwipePath.SAMPLE_COUNT)
    private var normPathX = FloatArray(SwipePath.SAMPLE_COUNT)
    private var normPathY = FloatArray(SwipePath.SAMPLE_COUNT)

    // The candidate: its key centres, its ideal path, and that path normalised.
    private var keyX = FloatArray(INITIAL_WORD_CAPACITY)
    private var keyY = FloatArray(INITIAL_WORD_CAPACITY)
    private var idealX = FloatArray(SwipePath.SAMPLE_COUNT)
    private var idealY = FloatArray(SwipePath.SAMPLE_COUNT)
    private var normIdealX = FloatArray(SwipePath.SAMPLE_COUNT)
    private var normIdealY = FloatArray(SwipePath.SAMPLE_COUNT)

    /**
     * Takes an already-sampled gesture and does everything that does not depend on a word.
     *
     * False for a path that is not a gesture — nothing to compare against, and the caller's answer
     * to that is to offer nothing. The arrays grow if this gesture has more points than the last,
     * which is the only allocation a workspace ever does after the first gesture.
     */
    fun prepare(sampled: List<SwipePoint>): Boolean {
        // Empty, not "fewer than two": a one-point path is still comparable point-for-point, and
        // it is `fillIdeal` that refuses to build a path for it. Rejecting it here would quietly
        // change what the channel functions answer for a tap.
        if (sampled.isEmpty()) {
            count = 0
            return false
        }
        if (pathX.size < sampled.size) grow(sampled.size)
        for (i in sampled.indices) {
            pathX[i] = sampled[i].x
            pathY[i] = sampled[i].y
        }
        count = sampled.size
        normalise(pathX, pathY, normPathX, normPathY, count)
        return true
    }

    /**
     * Fills this workspace's ideal path with a perfect trace of [word], or returns false if the
     * layout cannot spell it or it is too short to have a path at all.
     */
    internal fun fillIdeal(word: String, keyMap: KeyMap): Boolean {
        if (count < 2 || word.length < 2) return false
        if (keyX.size < word.length) {
            val size = maxOf(word.length, keyX.size * 2)
            keyX = FloatArray(size)
            keyY = FloatArray(size)
        }
        for (i in word.indices) {
            val x = keyMap.centreXOf(word[i])
            if (x.isNaN()) return false
            keyX[i] = x
            keyY[i] = keyMap.centreYOf(word[i])
        }
        if (!SwipePath.resampleInto(keyX, keyY, word.length, idealX, idealY, count)) return false
        normalise(idealX, idealY, normIdealX, normIdealY, count)
        return true
    }

    /**
     * Loads an arbitrary path as the candidate, instead of building one from a word.
     *
     * Only for the list-taking convenience functions on [SwipeScorer], which compare two paths
     * someone already has. False when it cannot stand in for the prepared gesture's partner — a
     * different number of points — which is the case those functions answer with a zero score.
     */
    internal fun loadIdeal(points: List<SwipePoint>): Boolean {
        if (count < 1 || points.size != count) return false
        for (i in 0 until count) {
            idealX[i] = points[i].x
            idealY[i] = points[i].y
        }
        normalise(idealX, idealY, normIdealX, normIdealY, count)
        return true
    }

    /** How near the gesture stays to the prepared candidate, in key widths. */
    internal fun locationScore(keyWidth: Float): Float {
        if (count < 1 || keyWidth <= 0f) return 0f
        var total = 0f
        for (i in 0 until count) {
            total += SwipePath.distance(pathX[i] - idealX[i], pathY[i] - idealY[i])
        }
        return 1f / (1f + (total / count) / keyWidth)
    }

    /** How alike the two forms are, with position and size taken out of both. */
    internal fun shapeScore(): Float {
        if (count < 1) return 0f
        var total = 0f
        for (i in 0 until count) {
            total += SwipePath.distance(normPathX[i] - normIdealX[i], normPathY[i] - normIdealY[i])
        }
        return 1f / (1f + total / count)
    }

    private fun grow(size: Int) {
        pathX = FloatArray(size)
        pathY = FloatArray(size)
        normPathX = FloatArray(size)
        normPathY = FloatArray(size)
        idealX = FloatArray(size)
        idealY = FloatArray(size)
        normIdealX = FloatArray(size)
        normIdealY = FloatArray(size)
    }

    private companion object {
        /** Longer words grow the two key arrays; this covers almost every word in any dictionary. */
        const val INITIAL_WORD_CAPACITY = 32

        /**
         * Centred on the origin and scaled to unit root-mean-square radius, in place.
         *
         * The centroid and the radius accumulate in `Double` as they did before the rewrite: 64
         * single-precision additions of screen coordinates lose enough to move a score's last
         * digits, and the point of this change is that no score moves.
         */
        fun normalise(srcX: FloatArray, srcY: FloatArray, dstX: FloatArray, dstY: FloatArray, count: Int) {
            var sumX = 0.0
            var sumY = 0.0
            for (i in 0 until count) {
                sumX += srcX[i].toDouble()
                sumY += srcY[i].toDouble()
            }
            // Converted to Float and *then* divided, as before the rewrite. Dividing in Double
            // first would be marginally more accurate and would move scores in the last digits,
            // and the one promise this change makes is that no score moves.
            val centreX = sumX.toFloat() / count
            val centreY = sumY.toFloat() / count
            var squared = 0.0
            for (i in 0 until count) {
                val dx = srcX[i] - centreX
                val dy = srcY[i] - centreY
                squared += (dx * dx + dy * dy).toDouble()
            }
            val scale = sqrt(squared / count).toFloat()
            if (scale <= 0f) {
                for (i in 0 until count) {
                    dstX[i] = 0f
                    dstY[i] = 0f
                }
                return
            }
            for (i in 0 until count) {
                dstX[i] = (srcX[i] - centreX) / scale
                dstY[i] = (srcY[i] - centreY) / scale
            }
        }
    }
}
