// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.math.abs
import kotlin.math.sqrt

/** A word the decoder offers for a gesture, with its combined score. */
data class SwipeCandidate(val word: String, val score: Float)

/**
 * Where a word left the pipeline, in the order the gates run.
 *
 * The order is the design: two map lookups reject most of the index before [NOT_COVERED] walks
 * every letter of what is left, and only [SURVIVED] words are scored. Naming the stages makes that
 * claim measurable — see `pruneHistogram`.
 */
enum class PruneStage { TOO_SHORT, FIRST_KEY, LAST_KEY, NOT_COVERED, LENGTH, SURVIVED }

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
    /** Built once here, not per decode: it depends on the words alone, never on the layout. */
    private val buckets = WordBuckets(index)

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

        // Three candidates kept by bounded insert rather than sorting every survivor.
        val best = ArrayList<SwipeCandidate>(max + 1)
        walk(start, end, travelled, keyMap, onGroup = { _, _ -> }, onKeyTest = {}) { word, stage ->
            if (stage == PruneStage.SURVIVED) {
                val score = SwipeScorer.score(sampled, word, keyMap, weights)
                if (score != null && (best.size < max || outranks(score, word.word, best.last()))) {
                    var at = best.size
                    while (at > 0 && outranks(score, word.word, best[at - 1])) at--
                    best.add(at, SwipeCandidate(word.word, score))
                    if (best.size > max) best.removeAt(best.size - 1)
                }
            }
        }
        return best
    }

    /**
     * Walks the index for one gesture, letter group by letter group.
     *
     * The two key gates read nothing but a word's first and last letter, so this tests each letter
     * once and rejects its whole group together — a few dozen distance tests in place of two per
     * word. Words in a group that survives both tests then go through [stageOf] unchanged, which is
     * the *only* place a word's stage is decided: this function narrows the search, it never
     * classifies. [stageOf] repeats the two key tests for those few words, which is a rounding
     * error against the scan it replaces and the price of having one gate rather than two.
     *
     * [onGroup] receives bulk rejections, [onKeyTest] fires once per distance test, [onWord] once
     * per word that reaches the gate. All three are inlined, so a caller that wants none of the
     * bookkeeping — [decode] — pays nothing for it.
     */
    private inline fun walk(
        start: SwipePoint,
        end: SwipePoint,
        travelled: Float,
        keyMap: KeyMap,
        onGroup: (PruneStage, Int) -> Unit,
        onKeyTest: () -> Unit,
        onWord: (IndexedWord, PruneStage) -> Unit,
    ) {
        if (buckets.tooShort > 0) onGroup(PruneStage.TOO_SHORT, buckets.tooShort)
        for ((firstChar, byLast) in buckets.byFirstThenLast) {
            val groupSize = buckets.sizeByFirst[firstChar] ?: 0
            val firstX = keyMap.centreXOf(firstChar)
            val keyWidth = keyMap.widthOf(firstChar)
            if (firstX.isNaN() || keyWidth == null) {
                onGroup(PruneStage.NOT_COVERED, groupSize)
                continue
            }
            val radius = FIRST_LAST_KEY_RADIUS * keyWidth
            onKeyTest()
            if (distance(firstX, keyMap.centreYOf(firstChar), start.x, start.y) > radius) {
                onGroup(PruneStage.FIRST_KEY, groupSize)
                continue
            }
            for ((lastChar, words) in byLast) {
                val lastX = keyMap.centreXOf(lastChar)
                if (lastX.isNaN()) {
                    onGroup(PruneStage.NOT_COVERED, words.size)
                    continue
                }
                onKeyTest()
                if (distance(lastX, keyMap.centreYOf(lastChar), end.x, end.y) > radius) {
                    onGroup(PruneStage.LAST_KEY, words.size)
                    continue
                }
                for (word in words) onWord(word, stageOf(word.word, keyMap, start, end, travelled))
            }
        }
    }

    /** Which gate rejected [word], or [PruneStage.SURVIVED]. The single gate the hot loop and every
     *  measurement both go through, so neither can drift from the other. */
    private fun stageOf(
        word: String,
        keyMap: KeyMap,
        start: SwipePoint,
        end: SwipePoint,
        travelled: Float,
    ): PruneStage {
        if (word.length < 2) return PruneStage.TOO_SHORT
        // Cheapest test first, and it rejects most of the index: one map lookup against the point
        // the finger started from. `covers` walks every letter, so it must not run before this.
        val firstX = keyMap.centreXOf(word.first())
        if (firstX.isNaN()) return PruneStage.NOT_COVERED
        val keyWidth = keyMap.widthOf(word.first()) ?: return PruneStage.NOT_COVERED
        val radius = FIRST_LAST_KEY_RADIUS * keyWidth
        if (distance(firstX, keyMap.centreYOf(word.first()), start.x, start.y) > radius)
            return PruneStage.FIRST_KEY

        val lastX = keyMap.centreXOf(word.last())
        if (lastX.isNaN()) return PruneStage.NOT_COVERED
        if (distance(lastX, keyMap.centreYOf(word.last()), end.x, end.y) > radius)
            return PruneStage.LAST_KEY

        if (!keyMap.covers(word)) return PruneStage.NOT_COVERED

        // How far a perfect trace of this word would travel, against how far the finger did. The
        // tolerance is **relative**: a fixed two key widths is generous for a three-letter word
        // and far too tight for a long one, because a finger rounds every interior corner and so
        // travels systematically less than the key-centre polyline. An absolute gate pruned
        // genuine traces of long words away, invisibly — the word simply never appeared.
        var expected = 0f
        for (i in 1..word.lastIndex) {
            expected += distance(
                keyMap.centreXOf(word[i - 1]), keyMap.centreYOf(word[i - 1]),
                keyMap.centreXOf(word[i]), keyMap.centreYOf(word[i]),
            )
        }
        val tolerance = keyWidth * LENGTH_SLACK + LENGTH_SLACK_FRACTION * expected
        return if (abs(expected - travelled) <= tolerance) PruneStage.SURVIVED else PruneStage.LENGTH
    }

    /** Which gate [word] stops at for this gesture, decided by the per-word gate alone with no
     *  bucket pre-filter in front of it. Resamples the path, so it is for measuring one word, not
     *  for a loop over an index — [pruneHistogram] is that — and it is the reference the bucketed
     *  walk is tested against. */
    internal fun stageFor(word: String, keyMap: KeyMap, points: List<SwipePoint>): PruneStage {
        val sampled = SwipePath.resample(points, SwipePath.SAMPLE_COUNT)
        if (sampled.isEmpty()) return PruneStage.TOO_SHORT
        return stageOf(word, keyMap, sampled.first(), sampled.last(), SwipePath.arcLength(sampled))
    }

    /** What one gesture cost: where every word of the index stopped, and how many distance tests
     *  the two key gates needed to get there. */
    internal data class PruneWork(val stages: Map<PruneStage, Int>, val keyTests: Int)

    /**
     * How many of the index's words each gate removes for this gesture.
     *
     * The latency argument rests entirely on most of the index never reaching the scorer, and that
     * is a number, not an assertion. Same walk and same gate as [decode], so what this reports is
     * what the hot loop does; it just counts instead of scoring.
     */
    internal fun pruneHistogram(points: List<SwipePoint>, keyMap: KeyMap): Map<PruneStage, Int> =
        pruneWork(points, keyMap).stages

    internal fun pruneWork(points: List<SwipePoint>, keyMap: KeyMap): PruneWork {
        val counts = LinkedHashMap<PruneStage, Int>()
        for (stage in PruneStage.entries) counts[stage] = 0
        val sampled = SwipePath.resample(points, SwipePath.SAMPLE_COUNT)
        if (sampled.isEmpty()) return PruneWork(counts, 0)
        var keyTests = 0
        walk(
            sampled.first(), sampled.last(), SwipePath.arcLength(sampled), keyMap,
            onGroup = { stage, count -> counts[stage] = counts.getValue(stage) + count },
            onKeyTest = { keyTests++ },
        ) { _, stage -> counts[stage] = counts.getValue(stage) + 1 }
        return PruneWork(counts, keyTests)
    }

    /**
     * Whether a word with this score should sit above [other].
     *
     * Higher score wins; an exact tie is broken by spelling. **Not by prior** — the prior is
     * already one of the three channels inside the score, so weighing it again here would count it
     * twice. The tie-break exists so a decode does not depend on the order the index is walked in:
     * bucketing changed that order, and with it which of two identically-scoring words came first.
     */
    private fun outranks(score: Float, word: String, other: SwipeCandidate): Boolean =
        if (score != other.score) score > other.score else word < other.word

    /** `hypot` widens to double and calls a correctly-rounded libm routine that ART does not
     *  intrinsify; this runs hundreds of thousands of times per decode. */
    private fun distance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x1 - x2
        val dy = y1 - y2
        return sqrt(dx * dx + dy * dy)
    }

    companion object {
        /** How far, in key widths, a word's first and last keys may sit from the path's ends.
         *  A starting value; the baseline measurement is what makes it answerable. */
        const val FIRST_LAST_KEY_RADIUS = 1.5f

        /** The fixed part of the length tolerance, in key widths. */
        const val LENGTH_SLACK = 2f

        /** The part of the length tolerance that grows with the word: a finger rounds every
         *  corner, so the longer the word the more it undershoots. */
        const val LENGTH_SLACK_FRACTION = 0.2f
    }
}
