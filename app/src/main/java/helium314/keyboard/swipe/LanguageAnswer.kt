// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import java.util.Locale

/**
 * What one active language says about a word after the previous one.
 *
 * [weight] is how much that language is being written, from `LocaleWeighting`. [probability] is the
 * dictionary's own number, 0..255. [lift] is the same answer on a scale two dictionaries share.
 */
data class LanguageAnswer(
    val locale: Locale,
    val weight: Float,
    val probability: Int,
    val lift: Float,
) {
    companion object {
        /** The dictionary does not know the pair. */
        const val NO_LIFT = -1f

        /**
         * How far a pair raises a word above its own [frequency], from 0 to 1.
         *
         * The dictionary format stores a pair as a step between the word's frequency and 255, so
         * [probability] of a common word is high after anything at all. This undoes that. Both
         * numbers must come from the same dictionary: the Czech pairs sit in one that gives every
         * word frequency 1, beside a main dictionary that does not.
         */
        @JvmStatic fun lift(probability: Int, frequency: Int): Float = when {
            probability < 0 || frequency < 0 -> NO_LIFT
            frequency >= MAX_PROBABILITY -> 0f
            else -> ((probability - frequency) / (MAX_PROBABILITY - frequency)).coerceIn(0f, 1f)
        }

        const val MAX_PROBABILITY = 255f
    }
}
