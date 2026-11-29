// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

/**
 * Which keys one stroke passed near.
 *
 * **Why this exists.** Replaying 11 872 recorded gestures left the p95 decode scoring 2 000 words.
 * The two cheap gates only look at a word's first and last letter, so every word with the right
 * ends survived to be scored however little the stroke had to do with its middle — and after index
 * bucketing removed the linear scan, that scoring *is* the latency tail. The length gate, the only
 * one that looked at the stroke at all, rejected 1.9 %.
 *
 * So: measure to each key once per gesture, then a word's every letter has to be a key the finger
 * actually went near. One set lookup per letter, and it gets sharper as words get longer, which is
 * where the tail lives.
 *
 * This is a **gate**, so its one unforgivable error is rejecting a word that was really swiped.
 * [radiusInKeyWidths] is what trades that away against discrimination, and it is answered by the
 * replay harness, not by taste.
 */
class StrokeKeys private constructor(private val near: Set<Char>) {

    /**
     * Whether the finger passed near every letter of [word], give or take [allowedMisses] of them.
     * A letter the layout cannot produce counts as a miss, since it was certainly never traversed.
     *
     * The forgiveness is not a softening of the idea — it is what the recorded gestures demanded.
     * Requiring every letter threw away a third of the correct answers at a radius tight enough to
     * discriminate, because a finger rounds corners by more than a key width.
     */
    fun traversed(word: String, allowedMisses: Int = 0): Boolean {
        var missed = 0
        for (char in word) {
            if (!near.contains(char.lowercaseChar()) && ++missed > allowedMisses) return false
        }
        return true
    }

    /** How many characters the stroke went near, popups included. For measurement. */
    internal val size: Int get() = near.size

    companion object {
        /**
         * The keys within [radiusInKeyWidths] of any point of [sampled], as a set of every
         * character they produce — so an accent is traversed whenever its base key is, which is
         * what lets c-e-s-k-y decode to `česky`.
         *
         * One pass per key rather than per character, and the distance test stops at the first
         * point that is near enough: the cost is at most keys × samples, paid once per gesture
         * instead of once per word.
         */
        fun of(sampled: List<SwipePoint>, keyMap: KeyMap, radiusInKeyWidths: Float): StrokeKeys {
            if (sampled.isEmpty()) return StrokeKeys(emptySet())
            val near = HashSet<Char>()
            for ((rect, chars) in keyMap.keys) {
                val radius = radiusInKeyWidths * rect.width
                val limit = radius * radius
                val cx = rect.centreX
                val cy = rect.centreY
                for (point in sampled) {
                    val dx = cx - point.x
                    val dy = cy - point.y
                    // Squared distances: this runs keys x samples times per gesture and the
                    // comparison is exact either way.
                    if (dx * dx + dy * dy <= limit) {
                        near.addAll(chars)
                        break
                    }
                }
            }
            return StrokeKeys(near)
        }
    }
}
