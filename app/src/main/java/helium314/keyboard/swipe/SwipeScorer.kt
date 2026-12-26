// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe


/**
 * How much each channel counts.
 *
 * [location] is `1f` by construction: the combiner divides by the weights' sum, so only the ratios
 * mean anything and there are two degrees of freedom, not three.
 *
 * **[prior] is `0.3f` since 2026-12-26**, when the prior became the dictionary's own frequency
 * ([WordPrior.FREQUENCY]) instead of an even rank. Against the rank at its best weight, `0.15f`, that
 * put the right word first in 28 more gestures and lost 10 of the 850 it was chosen on, and
 * gained 40 for 8 and 56 for 19 on Czech and English recordings nothing was tuned on. The numbers are in
 * `docs/superpowers/notes/2026-12-26-swipe-word-frequency.md`. What follows is the rank's history,
 * and its weights mean nothing for the frequency.
 *
 * **The rank was swept on 2026-12-20 against an index built from real dictionaries**, which is the
 * measurement the earlier sweep said was owed and could not take. Holding [shape] at `1f` over 850
 * recorded gestures and 300 000 words from `cs/main_user.dict` and `en-US/main.dict`:
 *
 * | prior | 0.00 | **0.15** | 0.30 | 0.60 | 1.20 | 2.40 |
 * |---|---|---|---|---|---|---|
 * | top-1 | 0.5918 | **0.6200** | 0.5953 | 0.5129 | 0.4376 | 0.3541 |
 *
 * **`0.6f` was costing 10.7 points of top-1.** It had been swept on 2026-12-08 against replay
 * indexes built from each batch's own target words, where a correct answer is mentioned twice and
 * most of the vocabulary once — so the channel being swept was part answer key, and weighting it up
 * flattered itself. That sweep's own note said as much and asked for this one. A real prior is a
 * language frequency rank that knows nothing about the gesture just made, and a nearly flat one at
 * that: the Czech dictionary carries about 253 distinct probability values across 3.15 million
 * words, as `IndexBuilder`'s own tie-break comment records. Weighted heavily, it mostly adds noise.
 *
 * **[shape] stays at `1f`, now for a measured reason.** `2f` scores 0.6259 against this `1f`
 * row's 0.6200 — 0.59 points apart, where 2 sigma at n = 850 is 3.4 — so the grid cannot tell them
 * apart, and `1f` carries the better top-3 of the two (0.8094 against 0.8024).
 *
 * [location] is `1f` by construction: the combiner divides by the weights' sum, so only the ratios
 * mean anything and there are two degrees of freedom, not three.
 *
 * The table, the margins and what the change costs are in
 * `docs/superpowers/notes/2026-12-20-real-index-weight-sweep.md`; the sweep it replaces, in
 * `docs/superpowers/notes/2026-12-08-swipe-weight-sweep.md`.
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
