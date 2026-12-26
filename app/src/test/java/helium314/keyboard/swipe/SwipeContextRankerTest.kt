// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.latin.NgramContext
import helium314.keyboard.latin.NgramContext.WordInfo
import helium314.keyboard.latin.dictionary.Dictionary
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The re-rank, and the promise it must not break: *bez kontextu musí být výsledek stejný jako dnes*.
 * The promise is asserted on the floats, because "same order" would pass even if every score had
 * moved, and the scores go downstream into `SuggestedWordInfo`.
 */
class SwipeContextRankerTest {

    private val afterWord = NgramContext(WordInfo("pošli"))
    private val nowhere = NgramContext.EMPTY_PREV_WORDS_INFO
    private val sentenceStart = NgramContext.BEGINNING_OF_SENTENCE

    private fun answer(
        language: String, probability: Int = Dictionary.NOT_A_PROBABILITY, weight: Float = 1f, frequency: Int = 0,
    ) = LanguageAnswer(
        Locale.forLanguageTag(language), weight, probability, LanguageAnswer.lift(probability, frequency),
    )

    private fun english(probability: (String) -> Int) = { word: String -> listOf(answer("en", probability(word))) }

    /** hey best, hello a close second, he far behind. */
    private val candidates = listOf(
        SwipeCandidate("hey", 0.92f, listOf("en_US")),
        SwipeCandidate("hello", 0.90f, listOf("en_US")),
        SwipeCandidate("he", 0.55f, listOf("en_US")),
    )

    private val everything =
        ContextTuning(weight = 0.35f, allLanguages = true, lifted = true, languageStep = 0.05f)

    // ---- one language, as shipped

    @Test fun withoutContextNothingMovesAndNoScoreChanges() {
        val out = SwipeContextRanker.reranked(candidates, nowhere, answers = english { 255 })
        assertEquals(candidates, out, "the list changed although there was no context")
    }

    @Test fun withNoProbabilityForAnythingNothingMovesEither() {
        val out = SwipeContextRanker.reranked(candidates, afterWord, answers = english { -1 })
        assertEquals(candidates, out)
    }

    @Test fun aStrongPairLiftsACloseSecond() {
        val out = SwipeContextRanker.reranked(candidates, afterWord, answers = english { if (it == "hello") 255 else -1 })
        assertEquals(listOf("hello", "hey", "he"), out.map { it.word })
    }

    /** Context nudges; it does not rescue. A badly shaped word stays where it belongs. */
    @Test fun aStrongPairDoesNotRescueABadlyShapedWord() {
        val out = SwipeContextRanker.reranked(candidates, afterWord, answers = english { if (it == "he") 255 else -1 })
        assertEquals("hey", out.first().word, "context rescued a word whose shape was far worse")
    }

    @Test fun aLookupThatThrowsLeavesEverythingAlone() {
        val out = SwipeContextRanker.reranked(candidates, afterWord) { throw IllegalStateException("closed") }
        assertEquals(candidates, out, "a throwing lookup changed the list")
    }

    @Test fun anEmptyOrSingleListIsReturnedAsItIs() {
        val one = candidates.take(1)
        assertSame(one, SwipeContextRanker.reranked(one, afterWord, answers = english { 255 }))
        val empty = emptyList<SwipeCandidate>()
        assertSame(empty, SwipeContextRanker.reranked(empty, afterWord, answers = english { 255 }))
    }

    /** A probability of zero is a real answer and must not act like a missing one. */
    @Test fun aZeroProbabilityIsNotTreatedAsMissing() {
        val tied = listOf(SwipeCandidate("hey", 0.90f), SwipeCandidate("hello", 0.90f))
        val out = SwipeContextRanker.reranked(tied, afterWord, answers = english { if (it == "hello") 128 else 0 })
        assertEquals("hello", out.first().word, "the word with a real probability should lead")
    }

    /** What is on the phone before T3 is measured must be exactly what was there before T3. */
    @Test fun asShippedOnlyTheMainLanguageCounts() {
        val out = SwipeContextRanker.reranked(candidates, afterWord) {
            listOf(answer("cs", if (it == "hey") 102 else -1), answer("en", 255, weight = 0.9f))
        }
        assertEquals(listOf(0.92f * (1f + 0.35f * (102 / 255f)), 0.90f, 0.55f), out.map { it.score })
    }

    // ---- two languages

    @Test fun aPairOnlyTheSecondLanguageKnowsCounts() {
        val out = SwipeContextRanker.reranked(candidates, afterWord, ContextTuning(allLanguages = true)) {
            listOf(answer("cs"), answer("en", if (it == "hello") 255 else -1))
        }
        assertEquals("hello", out.first().word)
    }

    /**
     * The two scales. `the` is common, so its raw number is high after anything; `den` really does
     * follow the word before it, in a dictionary that gives every word frequency 1.
     */
    @Test fun aRealPairBeatsAWordThatIsOnlyCommon() {
        val pair = listOf(SwipeCandidate("the", 0.9f, listOf("en_US")), SwipeCandidate("den", 0.9f, listOf("cs")))
        fun first(lifted: Boolean) = SwipeContextRanker.reranked(
            pair, afterWord, ContextTuning(allLanguages = true, lifted = lifted),
        ) {
            if (it == "the") listOf(answer("cs"), answer("en", 226, frequency = 222))
            else listOf(answer("cs", 200, frequency = 1), answer("en"))
        }.first().word

        assertEquals("the", first(lifted = false), "the raw numbers no longer show the problem")
        assertEquals("den", first(lifted = true))
    }

    private fun writingCzech(word: String) = listOf(answer("cs", weight = 1f), answer("en", weight = 0.9f))

    @Test fun aWordOfTheOtherLanguageLosesALittle() {
        val out = SwipeContextRanker.reranked(
            listOf(SwipeCandidate("ten", 0.90f, listOf("en_US")), SwipeCandidate("tem", 0.88f, listOf("cs"))),
            afterWord, everything, ::writingCzech,
        )
        assertEquals(listOf("tem", "ten"), out.map { it.word })
        assertEquals(0.88f, out[0].score, "the language being written must keep its score exactly")
    }

    @Test fun aWordOfBothLanguagesOrOfNoneKnownLosesNothing() {
        val words = listOf(SwipeCandidate("to", 0.9f, listOf("en_US", "cs")), SwipeCandidate("olda", 0.8f))
        assertSame(words, SwipeContextRanker.reranked(words, afterWord, everything, ::writingCzech))
    }

    @Test fun atTheStartOfASentenceTheLanguageDoesNotCount() {
        assertSame(candidates, SwipeContextRanker.reranked(candidates, sentenceStart, everything, ::writingCzech))
    }

    /** Neither language is ahead, so neither may move. */
    @Test fun twoLanguagesWrittenEquallyChangeNothing() {
        val words = listOf(SwipeCandidate("ten", 0.90f, listOf("en_US")), SwipeCandidate("tem", 0.88f, listOf("cs")))
        val out = SwipeContextRanker.reranked(words, afterWord, everything) {
            listOf(answer("cs", weight = 0.975f), answer("en", weight = 0.975f))
        }
        assertSame(words, out)
    }

    @Test fun aLargerStepCostsMore() {
        fun score(step: Float) = SwipeContextRanker.reranked(
            candidates, afterWord, ContextTuning(languageStep = step), ::writingCzech,
        ).first().score
        assertEquals(0.92f * 0.9f, score(0.05f), 1e-6f)
        assertEquals(0.92f * 0.8f, score(0.1f), 1e-6f)
    }

    /** With one language only the scale may differ: switched back to raw, nothing else is left. */
    @Test fun withOneLanguageTheNewStepsChangeNothing() {
        val answers = english { if (it == "hello") 180 else 40 }
        assertEquals(
            SwipeContextRanker.reranked(candidates, afterWord, answers = answers),
            SwipeContextRanker.reranked(candidates, afterWord, everything.copy(lifted = false), answers),
        )
    }

    // ---- the shared scale

    @Test fun theLiftIsTheSameForTheSameStepAtAnyFrequency() {
        fun strongest(frequency: Int) = frequency + 16 * (255 - frequency) / 16.5f
        assertEquals(
            LanguageAnswer.lift(strongest(1).toInt(), 1),
            LanguageAnswer.lift(strongest(150).toInt(), 150),
            0.01f,
        )
    }

    @Test fun anUnknownPairHasNoLiftAndAKnownOneIsNeverNegative() {
        assertEquals(LanguageAnswer.NO_LIFT, LanguageAnswer.lift(-1, 100))
        assertEquals(LanguageAnswer.NO_LIFT, LanguageAnswer.lift(100, -1))
        assertEquals(0f, LanguageAnswer.lift(90, 100))
        assertTrue(LanguageAnswer.lift(255, 255) >= 0f)
    }
}
