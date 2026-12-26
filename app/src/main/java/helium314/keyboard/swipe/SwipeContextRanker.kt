// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.multilingual.LocaleWeighting

/**
 * How much the previous word and the language being written may move a gesture's candidates.
 *
 * [SHIPPED] is F3 as it was before T3. The rest is what T3 measures; see
 * `docs/superpowers/specs/2026-12-26-swipe-context-languages-design.md`.
 */
data class ContextTuning(
    /** A perfect pair multiplies a score by one plus this. */
    val weight: Float = 0.35f,
    /** Every active language is asked about the previous word, rather than the main one only. */
    val allLanguages: Boolean = false,
    /** Pairs count by [LanguageAnswer.lift] rather than by the dictionary's own number. */
    val lifted: Boolean = false,
    /** What a language loses per step of confidence it is behind. Zero ignores the language. */
    val languageStep: Float = 0f,
) {
    companion object {
        val SHIPPED = ContextTuning()
    }
}

/**
 * Re-ranks a gesture's candidates by the previous word and the language being written.
 *
 * It moves the scores and not only the order, because `SuggestionResults` sorts by score again on
 * the way in and drops whatever falls past its capacity.
 *
 * It multiplies, so that where nothing is known every factor is exactly 1 and the scores are the
 * same floats as without it. A fourth weighted term inside [SwipeScorer] would have changed its
 * divisor and moved every score in the app.
 */
object SwipeContextRanker {

    fun reranked(
        candidates: List<SwipeCandidate>,
        context: NgramContext,
        tuning: ContextTuning = ContextTuning.SHIPPED,
        answers: (String) -> List<LanguageAnswer>,
    ): List<SwipeCandidate> {
        if (!context.isValid || candidates.size < 2) return candidates
        // The start of a sentence is a context a dictionary may know pairs for, but the language of
        // the sentence before it says little about this one.
        val afterWord = !context.isBeginningOfSentenceContext
        return try {
            var moved = false
            val adjusted = candidates.map { candidate ->
                val known = answers(candidate.word)
                val pair = pairStrength(known, tuning)
                val language = if (afterWord) languageFactor(candidate.languages, known, tuning) else 1f
                if (pair == null && language == 1f) candidate
                else {
                    moved = true
                    candidate.copy(score = candidate.score * (1f + tuning.weight * (pair ?: 0f)) * language)
                }
            }
            // The original list when nothing was known. Sorted by a stable sort, so words whose
            // scores tie keep the decoder's own order.
            if (moved) adjusted.sortedByDescending { it.score } else candidates
        } catch (t: Throwable) {
            // A re-rank is never worth a gesture, let alone the keyboard. Throwable rather than
            // Exception for the same reason SwipeTyping.resultsWith gives.
            SwipeLog.error(TAG, "could not re-rank a gesture by context", t)
            candidates
        }
    }

    /** From 0 to 1, or null when no dictionary asked knows the pair. */
    private fun pairStrength(answers: List<LanguageAnswer>, tuning: ContextTuning): Float? =
        (if (tuning.allLanguages) answers else answers.take(1))
            .filter { it.probability >= 0 }
            .maxOfOrNull { if (tuning.lifted) it.lift else it.probability / LanguageAnswer.MAX_PROBABILITY }

    /**
     * 1 for a word of the language being written, less for a word only of another.
     *
     * A word of two languages takes the better one. A word whose language is not known, which is one
     * only the user has, is left alone.
     */
    private fun languageFactor(
        languages: List<String>,
        answers: List<LanguageAnswer>,
        tuning: ContextTuning,
    ): Float {
        if (tuning.languageStep == 0f || answers.size < 2) return 1f
        val own = answers.filter { answer -> languages.any { sameLanguage(it, answer) } }
        if (own.isEmpty()) return 1f
        // LocaleWeighting's weights fall by its own step, so a different one scales the distance to 1.
        val scale = tuning.languageStep / LocaleWeighting.GESTURE_STEP
        fun best(of: List<LanguageAnswer>) = of.maxOf { 1f - (1f - it.weight) * scale }
        return best(own) / best(answers)
    }

    /** A dictionary names itself `en_US` where the keyboard may be set to `en_GB`. */
    private fun sameLanguage(dictionary: String, answer: LanguageAnswer): Boolean =
        dictionary.substringBefore('_').substringBefore('-').equals(answer.locale.language, ignoreCase = true)

        private const val TAG = "SwipeContextRanker"
}
