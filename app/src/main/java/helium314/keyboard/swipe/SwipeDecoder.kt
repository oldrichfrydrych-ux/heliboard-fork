// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.math.abs
import kotlin.math.sqrt

/** A word the decoder offers for a gesture, with its combined score. */
data class SwipeCandidate(val word: String, val score: Float)

/**
 * Where a word left the pipeline, in the order the gates run.
 *
 * The order is the design: the two key gates reject most of the index by first and last letter
 * alone, [NOT_TRAVERSED] then asks whether the finger went near every *other* letter, and only
 * [SURVIVED] words are scored. Naming the stages makes that claim measurable — see `pruneHistogram`.
 */
enum class PruneStage { TOO_SHORT, FIRST_KEY, LAST_KEY, NOT_COVERED, NOT_TRAVERSED, LENGTH, SURVIVED }

/**
 * Every constant the pruning gates trade recall against work with.
 *
 * Gathered into one object because they are **answers to a measurement, not preferences**: the
 * replay harness sweeps them against recorded gestures, and defaults that cannot be overridden are
 * defaults that never get checked. The values here are the starting ones.
 */
data class PruneTuning(
    /** How far, in key widths, a word's first and last keys may sit from the path's ends. */
    val firstLastKeyRadius: Float = 1.5f,
    /**
     * How near the stroke must pass to a letter's key for that letter to count as traversed.
     *
     * **Swept on 1 872 recorded Czech gestures**, against [traversedMisses], and 1.2 is where the
     * frontier is. Tighter is where the intuition said to be — key centres sit one width apart, so
     * 1.2 reaches past the neighbouring key — but the recordings disagreed: at 0.9 the gate costs
     * up to 3.8 points of top-3 for 1.3× fewer scored words, and at 0.75 with no forgiveness it
     * threw away a third of the correct answers outright. Fingers round corners by more than a key
     * width, and that is not a tuning preference, it is what the data says.
     */
    val traversedKeyRadius: Float = 1.2f,
    /**
     * How many of a word's letters the stroke may have missed and still count.
     *
     * One. Zero costs 2-6 points of top-3 for roughly another 1.5× — a bad trade while recall is
     * the binding problem — and two barely prunes. At one, top-3 across the three Czech batches
     * moved +0.4, 0.0 and -1.1 points while the words reaching the scorer roughly halved.
     */
    val traversedMisses: Int = 1,
    /**
     * The lowest combined score a candidate may be offered with.
     *
     * Without this the decoder never declines. A gesture's score maps to `0..1_000_000` and the
     * suggestion strip drops only what is below `-2 000 000 000`, so **nothing a swipe produces is
     * ever suppressed downstream** — a scribble whose two ends happen to sit near some word's
     * first and last keys gets that word inserted. A decoder that cannot say "this was not a word"
     * leaves the keyboard no way to say it either.
     *
     * **Swept on 1 872 recorded Czech gestures.** Up to 0.50 the recall cost is nil or a tenth of a
     * point; at 0.55 it starts to bite and by 0.70 it collapses:
     *
     * | floor | top-1 | top-3 | candidates offered |
     * |---|---|---|---|
     * | 0.00 | 0.408 | 0.735 | 2.96 |
     * | **0.50** | **0.408** | **0.734** | **2.90** |
     * | 0.55 | 0.408 | 0.732 | 2.79 |
     * | 0.60 | 0.396 | 0.712 | 2.61 |
     * | 0.70 | 0.311 | 0.546 | 1.84 |
     *
     * 0.50 is the largest floor that costs no recall worth the name. **How much it rejects for a
     * gesture that is not a word is unmeasured**, because every recorded gesture is a real word
     * typed on purpose — there are no scribbles in the set. It is a floor chosen to be free, not
     * one shown to be sufficient.
     */
    val minimumScore: Float = 0.5f,
    /** The fixed part of the length tolerance, in key widths. */
    val lengthSlack: Float = 2f,
    /** The part of the length tolerance that grows with the word: a finger rounds every corner, so
     *  the longer the word the more it undershoots. */
    val lengthSlackFraction: Float = 0.2f,
)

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
    private val tuning: PruneTuning = PruneTuning(),
    /** How many points every gesture and every candidate's ideal path are reduced to. Both scoring
     *  channels and the ideal-path fill are linear in it, so it is the one dial that cuts the gates
     *  and the scorer together — which is why it is a parameter the harness can sweep. */
    private val sampleCount: Int = SwipePath.SAMPLE_COUNT,
) {
    /** Built once here, not per decode: it depends on the words alone, never on the layout. */
    private val buckets = WordBuckets(index)

    /** Reused across decodes, not just across the words of one decode. Scoring allocated a quarter
     *  of a million objects per gesture before this existed; now it allocates none. One decoder
     *  decodes one gesture at a time, which is what makes a shared buffer safe. */
    private val workspace = ScoreWorkspace()

    fun decode(
        points: List<SwipePoint>,
        keyMap: KeyMap,
        max: Int = 3,
        /** Leaves out words marked offensive. Here and not after, so they take no candidate's place. */
        blockOffensive: Boolean = true,
    ): List<SwipeCandidate> {
        if (index.words.isEmpty()) return emptyList()
        val sampled = SwipePath.resample(points, sampleCount)
        if (sampled.isEmpty()) return emptyList()

        if (!workspace.prepare(sampled)) return emptyList()

        // Three candidates kept by bounded insert rather than sorting every survivor.
        val best = ArrayList<SwipeCandidate>(max + 1)
        walk(sampled, keyMap, onGroup = { _, _ -> }, onKeyTest = {}) { word, stage ->
            if (stage == PruneStage.SURVIVED && !(blockOffensive && word.offensive)) {
                val score = SwipeScorer.scoreOrNaN(workspace, word, keyMap, weights)
                if (!score.isNaN() && score >= tuning.minimumScore &&
                    (best.size < max || outranks(score, word.word, best.last()))
                ) {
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
        sampled: List<SwipePoint>,
        keyMap: KeyMap,
        onGroup: (PruneStage, Int) -> Unit,
        onKeyTest: () -> Unit,
        onWord: (IndexedWord, PruneStage) -> Unit,
    ) {
        val start = sampled.first()
        val end = sampled.last()
        val travelled = SwipePath.arcLength(sampled)
        // Measured once per gesture, not once per word: that is the whole point of the gate.
        val strokeKeys = StrokeKeys.of(sampled, keyMap, tuning.traversedKeyRadius)
        if (buckets.tooShort > 0) onGroup(PruneStage.TOO_SHORT, buckets.tooShort)
        for ((firstChar, byLast) in buckets.byFirstThenLast) {
            val groupSize = buckets.sizeByFirst[firstChar] ?: 0
            val firstX = keyMap.centreXOf(firstChar)
            val keyWidth = keyMap.widthOf(firstChar)
            if (firstX.isNaN() || keyWidth == null) {
                onGroup(PruneStage.NOT_COVERED, groupSize)
                continue
            }
            val radius = tuning.firstLastKeyRadius * keyWidth
            onKeyTest()
            if (distance(firstX, keyMap.centreYOf(firstChar), start.x, start.y) > radius) {
                onGroup(PruneStage.FIRST_KEY, groupSize)
                continue
            }
            for ((lastChar, bucket) in byLast) {
                val words = bucket.words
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
                // Computed on this group's first gesture with this layout, then reused.
                val lengths = bucket.idealLengths(keyMap)
                for (i in words.indices) {
                    val word = words[i]
                    onWord(word, stageOf(
                        word.word, keyMap, strokeKeys, start, end, travelled, lengths[i],
                    ))
                }
            }
        }
    }

    /** Which gate rejected [word], or [PruneStage.SURVIVED]. The single gate the hot loop and every
     *  measurement both go through, so neither can drift from the other. */
    private fun stageOf(
        word: String,
        keyMap: KeyMap,
        strokeKeys: StrokeKeys,
        start: SwipePoint,
        end: SwipePoint,
        travelled: Float,
        /** How long a perfect trace of [word] is on this layout. The caller passes it because it is
         *  a constant of the word and the layout, cached per letter group rather than recomputed
         *  for every gesture; [SwipeScorer.idealPathLength] is the one place it is worked out. */
        expected: Float,
    ): PruneStage {
        if (word.length < 2) return PruneStage.TOO_SHORT
        // Cheapest test first, and it rejects most of the index: one map lookup against the point
        // the finger started from. The walks over every letter must not run before this.
        val firstX = keyMap.centreXOf(word.first())
        if (firstX.isNaN()) return PruneStage.NOT_COVERED
        val keyWidth = keyMap.widthOf(word.first()) ?: return PruneStage.NOT_COVERED
        val radius = tuning.firstLastKeyRadius * keyWidth
        if (distance(firstX, keyMap.centreYOf(word.first()), start.x, start.y) > radius)
            return PruneStage.FIRST_KEY

        val lastX = keyMap.centreXOf(word.last())
        if (lastX.isNaN()) return PruneStage.NOT_COVERED
        if (distance(lastX, keyMap.centreYOf(word.last()), end.x, end.y) > radius)
            return PruneStage.LAST_KEY

        // Did the finger go near every letter, not just the two ends? This subsumes "is the word
        // spellable on this layout" — a letter with no key was certainly never traversed — so it
        // replaces the old `keyMap.covers` call rather than joining it.
        if (!strokeKeys.traversed(word, tuning.traversedMisses)) return PruneStage.NOT_TRAVERSED

        // How far a perfect trace of this word would travel, against how far the finger did. The
        // tolerance is **relative**: a fixed two key widths is generous for a three-letter word
        // and far too tight for a long one, because a finger rounds every interior corner and so
        // travels systematically less than the key-centre polyline. An absolute gate pruned
        // genuine traces of long words away, invisibly — the word simply never appeared.
        val tolerance = keyWidth * tuning.lengthSlack + tuning.lengthSlackFraction * expected
        return if (abs(expected - travelled) <= tolerance) PruneStage.SURVIVED else PruneStage.LENGTH
    }

    /** Which gate [word] stops at for this gesture, decided by the per-word gate alone with no
     *  bucket pre-filter in front of it. Resamples the path, so it is for measuring one word, not
     *  for a loop over an index — [pruneHistogram] is that — and it is the reference the bucketed
     *  walk is tested against. */
    internal fun stageFor(word: String, keyMap: KeyMap, points: List<SwipePoint>): PruneStage {
        val sampled = SwipePath.resample(points, sampleCount)
        if (sampled.isEmpty()) return PruneStage.TOO_SHORT
        return stageOf(
            word, keyMap, StrokeKeys.of(sampled, keyMap, tuning.traversedKeyRadius),
            sampled.first(), sampled.last(), SwipePath.arcLength(sampled),
            SwipeScorer.idealPathLength(word, keyMap),
        )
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
        val sampled = SwipePath.resample(points, sampleCount)
        if (sampled.isEmpty()) return PruneWork(counts, 0)
        var keyTests = 0
        walk(
            sampled, keyMap,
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

}
