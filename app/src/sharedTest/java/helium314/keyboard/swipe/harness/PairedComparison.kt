// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

/**
 * Two decoders over the same gestures: how many the second fixed and how many it broke.
 *
 * Two recall percentages cannot say whether a difference is real, because most gestures are easy
 * and both get them right. Only the ones where they disagree carry evidence.
 */
data class PairedComparison(val fixed: Int, val broken: Int) {

    /** Exact two-sided McNemar: how likely a split this uneven is if neither decoder is better. */
    val p: Double
        get() {
            val n = fixed + broken
            if (n == 0) return 1.0
            var term = Math.pow(0.5, n.toDouble())
            var tail = 0.0
            for (k in 0..minOf(fixed, broken)) {
                tail += term
                term = term * (n - k) / (k + 1)
            }
            return minOf(1.0, 2 * tail)
        }

    override fun toString() = "+%d/-%d p=%.4f".format(fixed, broken, p)

    companion object {
        fun of(before: BooleanArray, after: BooleanArray): PairedComparison {
            require(before.size == after.size) { "not the same gestures: ${before.size} and ${after.size}" }
            return PairedComparison(
                fixed = before.indices.count { !before[it] && after[it] },
                broken = before.indices.count { before[it] && !after[it] },
            )
        }
    }
}
