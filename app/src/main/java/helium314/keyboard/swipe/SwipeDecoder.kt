// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.math.abs
import kotlin.math.hypot

/** A word the decoder offers for a gesture, with its combined score. */
data class SwipeCandidate(val word: String, val score: Float)

/**
 * Turns a gesture into ranked words.
 *
 * **Pruning is where the time budget is won or lost.** The spec allows under 50 ms per decode, and
 * a decode happens repeatedly while the finger is still moving — so a word that cannot plausibly
 * be what is being swiped must never reach the scorer. Three cheap tests do that: the layout can
 * spell it, its first and last keys are near the path's ends, and its length is plausible for how
 * far the finger has travelled.
 *
 * Returns nothing rather than guessing when the path is not a gesture or the index is not there;
 * the caller's answer to an empty list is to fall back.
 */
class SwipeDecoder(
    private val index: WordIndex,
    private val weights: ScoreWeights = ScoreWeights(),
) {
    fun decode(
        points: List<SwipePoint>,
        keyMap: KeyMap,
        max: Int = 3,
    ): List<SwipeCandidate> {
        if (index.words.isEmpty()) return emptyList()
        val sampled = SwipePath.resample(points, SwipePath.SAMPLE_COUNT)
        if (sampled.isEmpty()) return emptyList()

        val start = sampled.first()
        val end = sampled.last()
        val travelled = SwipePath.arcLength(sampled)

        val candidates = ArrayList<SwipeCandidate>()
        for (word in index.words) {
            if (!survivesPruning(word.word, keyMap, start, end, travelled)) continue
            val score = SwipeScorer.score(sampled, word, keyMap, weights) ?: continue
            candidates.add(SwipeCandidate(word.word, score))
        }
        return candidates.sortedByDescending { it.score }.take(max)
    }

    private fun survivesPruning(
        word: String,
        keyMap: KeyMap,
        start: SwipePoint,
        end: SwipePoint,
        travelled: Float,
    ): Boolean {
        if (word.length < 2 || !keyMap.covers(word)) return false
        val keyWidth = keyMap.widthOf(word.first()) ?: return false
        val radius = FIRST_LAST_KEY_RADIUS * keyWidth

        val (firstX, firstY) = keyMap.centreOf(word.first()) ?: return false
        if (hypot(firstX - start.x, firstY - start.y) > radius) return false
        val (lastX, lastY) = keyMap.centreOf(word.last()) ?: return false
        if (hypot(lastX - end.x, lastY - end.y) > radius) return false

        // How far a perfect trace of this word would travel, against how far the finger did, both
        // in key widths.
        var expected = 0f
        for (i in 1..word.lastIndex) {
            val (fromX, fromY) = keyMap.centreOf(word[i - 1]) ?: return false
            val (toX, toY) = keyMap.centreOf(word[i]) ?: return false
            expected += hypot(toX - fromX, toY - fromY)
        }
        return abs(expected - travelled) / keyWidth <= LENGTH_SLACK
    }

    companion object {
        /** How far, in key widths, a word's first and last keys may sit from the path's ends.
         *  A starting value; the baseline measurement is what makes it answerable. */
        const val FIRST_LAST_KEY_RADIUS = 1.5f

        /** How many key widths a word's expected path length may differ from the finger's. */
        const val LENGTH_SLACK = 2f
    }
}
