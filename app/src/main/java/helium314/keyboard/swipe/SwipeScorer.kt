// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * How much each channel counts. Starting values: the baseline measurement is what makes them
 * answerable, and tuning moves these and nothing else.
 */
data class ScoreWeights(val location: Float = 1f, val shape: Float = 1f, val prior: Float = 0.3f)

/**
 * How well a gesture matches a word.
 *
 * Two channels and a prior. **Location** asks whether the path went near the right keys, which is
 * what distinguishes words whose strokes look alike. **Shape** asks whether it traced the right
 * form once translation and scale are taken out, which is what lets a big sloppy swipe and a
 * small tidy one of the same word agree. The dictionary's prior breaks ties between words the
 * gesture genuinely cannot separate.
 *
 * Every score is `0f..1f`, higher is better. `null` means the word cannot be scored at all on this
 * layout — not that it scored badly.
 */
object SwipeScorer {

    /**
     * The path a perfect swipe of [word] would trace on this layout: through each letter's key
     * centre, resampled to [count] points.
     *
     * Null when the layout cannot spell the word, and null for a single letter — that is a tap,
     * and a tap has no path to compare against.
     */
    fun idealPath(word: String, keyMap: KeyMap, count: Int = SwipePath.SAMPLE_COUNT): List<SwipePoint>? {
        if (word.length < 2) return null
        val centres = ArrayList<SwipePoint>(word.length)
        for (char in word) {
            val (x, y) = keyMap.centreOf(char) ?: return null
            centres.add(SwipePoint(x, y, 0))
        }
        return SwipePath.resample(centres, count).takeIf { it.isNotEmpty() }
    }

    /** How near [sampled] stays to [ideal], in key widths. Falls as the path misses the keys. */
    fun locationScore(sampled: List<SwipePoint>, ideal: List<SwipePoint>, keyWidth: Float): Float {
        if (sampled.isEmpty() || sampled.size != ideal.size || keyWidth <= 0f) return 0f
        var total = 0f
        for (i in sampled.indices) {
            total += hypot(sampled[i].x - ideal[i].x, sampled[i].y - ideal[i].y)
        }
        return 1f / (1f + (total / sampled.size) / keyWidth)
    }

    /** How alike the two forms are, with position and size taken out of both. */
    fun shapeScore(sampled: List<SwipePoint>, ideal: List<SwipePoint>): Float {
        if (sampled.isEmpty() || sampled.size != ideal.size) return 0f
        val a = normalise(sampled)
        val b = normalise(ideal)
        var total = 0f
        for (i in a.indices) {
            total += hypot(a[i].first - b[i].first, a[i].second - b[i].second)
        }
        return 1f / (1f + total / a.size)
    }

    /**
     * The combined score for [word] against an already-sampled [sampled] path, or null if the
     * word cannot be scored on this layout.
     *
     * The caller resamples; this compares. `keyWidth` is taken from the width the layout gives the
     * word's first letter, so the location channel is in key widths on any keyboard size.
     */
    fun score(
        sampled: List<SwipePoint>,
        word: IndexedWord,
        keyMap: KeyMap,
        weights: ScoreWeights,
    ): Float? {
        if (sampled.isEmpty()) return null
        val ideal = idealPath(word.word, keyMap, sampled.size) ?: return null
        val keyWidth = keyMap.widthOf(word.word.first()) ?: return null
        val location = locationScore(sampled, ideal, keyWidth)
        val shape = shapeScore(sampled, ideal)
        val total = weights.location + weights.shape + weights.prior
        if (total <= 0f) return 0f
        return (location * weights.location + shape * weights.shape + word.prior * weights.prior) / total
    }

    /** Centred on the origin and scaled to unit root-mean-square radius. */
    private fun normalise(points: List<SwipePoint>): List<Pair<Float, Float>> {
        val centreX = points.sumOf { it.x.toDouble() }.toFloat() / points.size
        val centreY = points.sumOf { it.y.toDouble() }.toFloat() / points.size
        var squared = 0.0
        for (point in points) {
            val dx = point.x - centreX
            val dy = point.y - centreY
            squared += (dx * dx + dy * dy).toDouble()
        }
        val scale = sqrt(squared / points.size).toFloat()
        if (scale <= 0f) return points.map { 0f to 0f }
        return points.map { (it.x - centreX) / scale to (it.y - centreY) / scale }
    }
}
