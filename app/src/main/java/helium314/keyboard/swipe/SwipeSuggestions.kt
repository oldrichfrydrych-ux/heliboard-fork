// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.common.ComposedData
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.SettingsValuesForSuggestion
import helium314.keyboard.latin.suggestions.SuggestedWordInfo
import helium314.keyboard.latin.suggestions.SuggestionResults
import java.util.Locale

/**
 * The decoder's candidates, as the suggestion strip takes them.
 *
 * Two requirements, both of which fail **silently** if missed, which is why the spec names them.
 *
 * A score has to clear `Suggest.SUPPRESS_SUGGEST_THRESHOLD`: below it the batch path removes the
 * suggestion with no sign that it ever existed. A decoder score is `0f..1f`, so it is scaled into a
 * range that is both far clear of the threshold and fine enough that two candidates a hundredth
 * apart do not collapse into a tie — a tie would hand the decoder's ranking to the strip's own
 * comparator.
 *
 * And `sourceDict` has to carry the locale, because the batch path capitalises through
 * `sourceDict.mLocale`. The wrong locale is not a crash; it is a Turkish dotless i in a Czech
 * sentence.
 *
 * Everything after this is upstream's and untouched: dedup, the emoji shuffle, the threshold, the
 * strip.
 */
object SwipeSuggestions {

    /**
     * How many of the strip's slots a gesture may fill. The spec asks for three candidates, the
     * best inserted and the alternatives tappable.
     */
    const val CAPACITY = 3

    /**
     * How many the decoder is asked for, so context has something to re-rank.
     *
     * Asking for [CAPACITY] and re-ranking three already-plausible words cannot surface the right
     * word sitting fourth, which is the case F3 exists for. Widening is nearly free: `max` only
     * sizes the decoder's bounded best-of list (`SwipeDecoder` line 122), and the scoring loop runs
     * over the whole surviving index either way, so nothing extra is scored. The new cost is one
     * dictionary lookup per candidate.
     *
     * **Measured on the phone**, by `SwipeContextLookupOnDeviceTest`: eight lookups cost a median of
     * 38us and a p95 of 49us per gesture on a OnePlus CPH2493 running Android 16, against a budget of
     * 50 ms for a whole decode. That is a **tenth of a percent** of it, and sixteen would be about
     * two tenths.
     *
     * So latency does not decide this number and there was never a trade-off to make here. What
     * does decide it is quality: a wider pool gives context more chances to promote something odd,
     * and there is no data on that until the counters from F2 have run. Eight stays, now for a
     * measured reason rather than caution.
     */
    const val DECODE_WIDTH = 8

    /**
     * A decoder score of `1f` becomes this. Large enough to sit far above the suppression
     * threshold, and small enough that nothing downstream mistakes it for a native engine's score.
     */
    const val SCORE_SCALE = 1_000_000

    fun resultsFrom(
        candidates: List<SwipeCandidate>,
        ngramContext: NgramContext,
        locale: Locale,
    ): SuggestionResults {
        // DECODE_WIDTH, not CAPACITY: the strip shows three but the panel behind it shows the rest,
        // and SuggestionStripView.showMoreSuggestions declines when there is nothing past the strip.
        // Truncating here is what made a backspace-for-alternatives impossible (F5).
        val results = SuggestionResults(DECODE_WIDTH, ngramContext, false)
        val dictionary = SwipeDictionary(locale)
        for (candidate in candidates) {
            results.add(
                SuggestedWordInfo(
                    candidate.word,
                    "",
                    (candidate.score * SCORE_SCALE).toInt(),
                    SuggestedWordInfo.KIND_CORRECTION,
                    dictionary,
                    SuggestedWordInfo.NOT_AN_INDEX,
                    SuggestedWordInfo.NOT_A_CONFIDENCE,
                )
            )
        }
        return results
    }
}

/**
 * What a swiped word says it came from.
 *
 * Only ever a `sourceDict`: it is never asked for suggestions — the decoder has already produced
 * them — and never asked whether a word is in it. It exists so the locale travels with the
 * candidate, because the batch path capitalises through it, and a `PhonyDictionary` has no locale
 * at all.
 */
internal class SwipeDictionary(locale: Locale) : Dictionary(TYPE_SWIPE, locale) {

    override fun getSuggestions(
        composedData: ComposedData?,
        ngramContext: NgramContext?,
        proximityInfoHandle: Long,
        settingsValuesForSuggestion: SettingsValuesForSuggestion?,
        sessionId: Int,
        weightForLocale: Float,
        inOutWeightOfLangModelVsSpatialModel: FloatArray?,
    ): ArrayList<SuggestedWordInfo>? = null

    override fun isInDictionary(word: String?): Boolean = false

    internal companion object {
        const val TYPE_SWIPE = "swipe"
    }
}
