// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.multilingual

/**
 * How hard a language is held back while the user is writing in another one.
 *
 * With more than one language active, every dictionary is queried on every keystroke and the
 * results are merged into one score-ordered list. Each language's scores are first multiplied by
 * the weight computed here, from a "confidence" that counts how many words in a row have come
 * from that language. The weight is the entire language-preference mechanism: nothing else in the
 * merge knows which language a word came from, and there is no reserved slot in the suggestion
 * strip for a second language.
 *
 * That makes the size of the weight the whole design. Upstream used a 0.15 step for typed input,
 * so a language untouched for two words sat at 0.70 -- not a tie-break but a verdict. Its words
 * lost close calls they should have won and often never reached the three visible slots at all,
 * and after switching language mid-sentence it took two committed words to climb back. Gesture
 * input already used a third of that, 0.05, and did not have the problem.
 *
 * So typed input now uses the same 0.05 step: a language you are not currently writing in keeps
 * 0.9 of its score, one word brings it to 0.95, and an outright tie splits the difference. The
 * current language still wins genuine ties; it no longer wins arguments.
 */
object LocaleWeighting {
    /** Penalty per confidence step below the maximum, for typed input. */
    const val TYPING_STEP = 0.05f

    /** The same, for gesture input. Unchanged from upstream. */
    const val GESTURE_STEP = 0.05f

    /**
     * The multiplier for one language's suggestion scores.
     *
     * [confidence] is that language's own confidence and [otherConfidences] those of every other
     * active language, so a single active language weighs nothing. [maxConfidence] is the ceiling
     * confidence is clamped to.
     */
    fun weightForLocale(
        confidence: Int,
        otherConfidences: List<Int>,
        maxConfidence: Int,
        isGesturing: Boolean,
    ): Float {
        if (otherConfidences.isEmpty()) return 1f
        val step = if (isGesturing) GESTURE_STEP else TYPING_STEP
        if (confidence < maxConfidence) return 1f - step * (maxConfidence - confidence)
        // At the ceiling, but so is somebody else: neither language is clearly the one in use.
        if (otherConfidences.any { it >= confidence }) return 1f - step / 2f
        return 1f
    }
}
