// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe


/**
 * How much each channel counts.
 *
 * **Swept on 2026-12-08** over 1 872 recorded Czech gestures and 10 000 English ones, which is the
 * first time these were measured rather than guessed. [location] is `1f` by construction: the
 * combiner divides by the weights' sum, so only the ratios mean anything and there are two degrees
 * of freedom, not three.
 *
 * The old `prior = 0.3f` was costing about eleven points of top-1 — turning the prior channel off
 * entirely roughly halves top-1, and `0.3` sat on the steep part of that climb. Czech alone would
 * choose `1.2`, but the English batch, whose index is 58 618 words against Czech's ~10 000, peaks
 * at `0.6` and is made *worse* than the old defaults by `1.2`. The best prior weight falls
 * monotonically as the index grows, because the prior's mistakes are common-but-wrong words and a
 * bigger vocabulary holds more of them — and the shipped index is capped at 150 000, larger than
 * any batch measured. So `0.6` is the top of the defensible range, not a middle.
 *
 * [shape] earns little: in Czech every increase above `0.25` costs top-1, in English the best is
 * `0.5`, and Czech's preference is the stronger of the two.
 *
 * On the four batches together this moved Czech top-1/top-3 from 73.8 %/89.9 % to 84.7 %/92.7 %
 * and English from 57.3 %/75.8 % to 60.1 %/76.4 %. Every figure is a replay ceiling, and the
 * reasoning — including what is still unmeasured — is in
 * `docs/superpowers/notes/2026-12-08-swipe-weight-sweep.md`.
 */
data class ScoreWeights(val location: Float = 1f, val shape: Float = 0.25f, val prior: Float = 0.6f)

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

    /**
     * How far a perfect trace of [word] would travel on this layout: the key-centre polyline's
     * length, with no resampling and nothing allocated.
     *
     * `Float.NaN` when the layout cannot spell the word, and `0f` for a single letter — a tap
     * travels nowhere. The length gate's whole input, and a constant of the word and the layout,
     * which is why [LetterBucket] caches it rather than the gate recomputing it per gesture.
     */
    fun idealPathLength(word: String, keyMap: KeyMap): Float {
        var total = 0f
        for (i in 1 until word.length) {
            val fromX = keyMap.centreXOf(word[i - 1])
            val toX = keyMap.centreXOf(word[i])
            if (fromX.isNaN() || toX.isNaN()) return Float.NaN
            total += SwipePath.distance(toX - fromX, keyMap.centreYOf(word[i]) - keyMap.centreYOf(word[i - 1]))
        }
        return total
    }

    /**
     * How near [sampled] stays to [ideal], in key widths. Falls as the path misses the keys.
     *
     * Allocates a workspace per call, so it is for comparing two paths someone already has, not
     * for a loop over an index — [score] with a [ScoreWorkspace] is that. Both go through the same
     * channel code, which is the point: there is one implementation to be wrong.
     */
    fun locationScore(sampled: List<SwipePoint>, ideal: List<SwipePoint>, keyWidth: Float): Float {
        if (keyWidth <= 0f) return 0f
        val workspace = ScoreWorkspace()
        if (!workspace.prepare(sampled) || !workspace.loadIdeal(ideal)) return 0f
        return workspace.locationScore(keyWidth)
    }

    /** How alike the two forms are, with position and size taken out of both. */
    fun shapeScore(sampled: List<SwipePoint>, ideal: List<SwipePoint>): Float {
        val workspace = ScoreWorkspace()
        if (!workspace.prepare(sampled) || !workspace.loadIdeal(ideal)) return 0f
        return workspace.shapeScore()
    }

    /**
     * The combined score for [word] against an already-sampled [sampled] path, or null if the
     * word cannot be scored on this layout.
     *
     * Builds a workspace per call. Convenient for one word; for a whole index, prepare a workspace
     * once and use the overload below, which is what a decode does.
     */
    fun score(
        sampled: List<SwipePoint>,
        word: IndexedWord,
        keyMap: KeyMap,
        weights: ScoreWeights,
    ): Float? {
        val workspace = ScoreWorkspace()
        if (!workspace.prepare(sampled)) return null
        return score(workspace, word, keyMap, weights)
    }

    /**
     * The combined score for [word] against the gesture already prepared in [workspace].
     *
     * **The hot path**, and the reason the workspace exists: the gesture's resampling and its
     * normalised form are computed once in [ScoreWorkspace.prepare], and each candidate writes its
     * ideal path into buffers that are reused. Nothing is allocated per word. On the phone this
     * channel was 77 % of a median decode, and almost all of that was garbage, not arithmetic.
     *
     * `keyWidth` comes from the width the layout gives the word's first letter, so the location
     * channel is in key widths on any keyboard size.
     */
    fun score(
        workspace: ScoreWorkspace,
        word: IndexedWord,
        keyMap: KeyMap,
        weights: ScoreWeights,
    ): Float? = scoreOrNaN(workspace, word, keyMap, weights).takeIf { !it.isNaN() }

    /**
     * [score] without the box.
     *
     * `Float?` is a boxed `Float`, so a nullable return allocates one object for every candidate
     * scored — the last allocation left in the hot loop once the workspace removed the rest, and
     * the measurement that caught it reads 33 bytes per word with it and nothing without. `NaN`
     * says "cannot be scored on this layout"; a real score is `1f / (1f + something non-negative)`
     * and so can never be NaN.
     */
    fun scoreOrNaN(
        workspace: ScoreWorkspace,
        word: IndexedWord,
        keyMap: KeyMap,
        weights: ScoreWeights,
    ): Float {
        if (!workspace.fillIdeal(word.word, keyMap)) return Float.NaN
        val keyWidth = keyMap.widthOrNaN(word.word.first())
        if (keyWidth.isNaN()) return Float.NaN
        val location = workspace.locationScore(keyWidth)
        val shape = workspace.shapeScore()
        val total = weights.location + weights.shape + weights.prior
        if (total <= 0f) return 0f
        return (location * weights.location + shape * weights.shape + word.prior * weights.prior) / total
    }
}
