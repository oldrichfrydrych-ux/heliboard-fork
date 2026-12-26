// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.math.ln
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** How a dictionary's own frequencies become the prior a gesture's candidates are weighed with. */
class WordPriorTest {
    /** One word at 200, two at 100, seven at 10: ten words, ranks 1, 2, 2, 4, 4... */
    private val counts = IntArray(256).also { it[200] = 1; it[100] = 2; it[10] = 7 }

    @Test fun theMostFrequentWordGetsOneUnderEveryFormula() {
        for (formula in WordPrior.entries) assertEquals(1f, formula.byFrequency(counts)[200], formula.name)
    }

    @Test fun sharedRankFallsEvenlyWithTheRank() {
        val prior = WordPrior.SHARED_RANK.byFrequency(counts)
        assertEquals(1f - 1f / 9f, prior[100], 1e-6f)
        assertEquals(1f - 3f / 9f, prior[10], 1e-6f)
    }

    @Test fun logRankFallsWithTheLogarithmOfTheRank() {
        val prior = WordPrior.LOG_RANK.byFrequency(counts)
        assertEquals((1 - ln(2.0) / ln(10.0)).toFloat(), prior[100], 1e-6f)
        assertEquals((1 - ln(4.0) / ln(10.0)).toFloat(), prior[10], 1e-6f)
    }

    @Test fun frequencyIsReadAgainstTheDictionarysOwnTop() {
        val prior = WordPrior.FREQUENCY.byFrequency(counts)
        assertEquals(0.5f, prior[100], 1e-6f)
        assertEquals(0.05f, prior[10], 1e-6f)
    }

    /** The figures the design rests on: the gap between ranks 100 and 1 000 of 170 000. */
    @Test fun theLogarithmSeparatesCommonWordsWhereTheRankDoesNot() {
        val large = IntArray(256).also { it[250] = 99; it[200] = 900; it[100] = 169_001 }
        fun gap(formula: WordPrior) = formula.byFrequency(large).let { it[200] - it[100] }
        assertEquals(0.0053f, gap(WordPrior.SHARED_RANK), 1e-4f)
        assertEquals(0.191f, gap(WordPrior.LOG_RANK), 1e-3f)
    }

    /** ln(1) is zero, so a dictionary of one word would divide by it. */
    @Test fun aSingleWordAndAnEmptySourceStayFinite() {
        val one = IntArray(256).also { it[7] = 1 }
        for (formula in WordPrior.entries) {
            assertEquals(1f, formula.byFrequency(one)[7], formula.name)
            assertTrue(formula.byFrequency(IntArray(256)).all { it == 0f }, formula.name)
        }
    }
}
