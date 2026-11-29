// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import helium314.keyboard.latin.makedict.DictIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Turning a dictionary's words and probabilities into a bounded, comparable index.
 *
 * Two jobs, and both are about the vocabulary spanning two languages. The cap is what keeps a
 * million-word Czech dictionary inside the memory budget; the rank normalisation is what stops one
 * language swamping the other, because `WordProperty.probability` is only normalised *within* its
 * own dictionary.
 */
class IndexBuilderTest {
    /** Review Focus: the cap is what keeps a million-word dictionary inside the memory budget. */
    @Test fun theCapKeepsTheMostProbableWords() {
        val words = (1..100).map { "w$it" to it }
        val kept = IndexBuilder.fromProbabilities(words, cap = 10)
        assertEquals(10, kept.size)
        assertEquals("w100", kept.first().word)
        assertTrue(kept.none { it.word == "w1" })
    }

    /** Probabilities are normalised within a dictionary, so one language would swamp the other
     *  unless each source is rank-normalised to the same 0..1 scale. */
    @Test fun priorsAreRankNormalisedWithinASource() {
        val kept = IndexBuilder.fromProbabilities(listOf("a" to 10, "b" to 200, "c" to 3), cap = 10)
        assertEquals(1f, kept.first { it.word == "b" }.prior)
        assertTrue(kept.first { it.word == "c" }.prior < kept.first { it.word == "a" }.prior)
        assertTrue(kept.all { it.prior in 0f..1f })
    }

    @Test fun twoSourcesWithDifferentProbabilityScalesStayComparable() {
        val cs = IndexBuilder.fromProbabilities(listOf("ano" to 255, "ne" to 250), cap = 10)
        val en = IndexBuilder.fromProbabilities(listOf("yes" to 12, "no" to 11), cap = 10)
        val merged = IndexBuilder.merge(listOf(cs, en))
        assertEquals(1f, merged.words.first { it.word == "ano" }.prior)
        assertEquals(1f, merged.words.first { it.word == "yes" }.prior)
    }

    @Test fun mergingKeepsTheHigherPriorForADuplicateWord() {
        val a = listOf(IndexedWord("no", 0.2f))
        val b = listOf(IndexedWord("no", 0.9f))
        assertEquals(0.9f, IndexBuilder.merge(listOf(a, b)).words.single { it.word == "no" }.prior)
    }

    /**
     * Review: the walk indexed everything the dictionary held. Upstream's own word-list walk
     * (`GestureDataScreen`'s `addWords`) filters non-words, single letters, entries rarer than 2,
     * all-uppercase forms where the script has cases, and offensive words when the user has asked
     * for those to be blocked. Without that the index offers non-words and offers offensive words
     * regardless of a setting the rest of the keyboard honours.
     */
    @Test fun aNonWordIsNotIndexed() {
        assertFalse(IndexBuilder.shouldIndex("the", 100, isNotAWord = true, isOffensive = false,
            blockOffensive = false, scriptHasCases = true))
    }

    @Test fun aSingleLetterIsNotIndexed() {
        assertFalse(IndexBuilder.shouldIndex("a", 200, isNotAWord = false, isOffensive = false,
            blockOffensive = false, scriptHasCases = true))
    }

    @Test fun aTooRareEntryIsNotIndexed() {
        assertFalse(IndexBuilder.shouldIndex("zzzz", 2, isNotAWord = false, isOffensive = false,
            blockOffensive = false, scriptHasCases = true))
        assertTrue(IndexBuilder.shouldIndex("zzzz", 3, isNotAWord = false, isOffensive = false,
            blockOffensive = false, scriptHasCases = true))
    }

    @Test fun anOffensiveEntryIsIndexedOnlyWhenNotBlocked() {
        assertFalse(IndexBuilder.shouldIndex("word", 100, isNotAWord = false, isOffensive = true,
            blockOffensive = true, scriptHasCases = true))
        assertTrue(IndexBuilder.shouldIndex("word", 100, isNotAWord = false, isOffensive = true,
            blockOffensive = false, scriptHasCases = true))
    }

    @Test fun anAllUppercaseEntryIsNotIndexedWhereTheScriptHasCases() {
        assertFalse(IndexBuilder.shouldIndex("ČSN", 100, isNotAWord = false, isOffensive = false,
            blockOffensive = false, scriptHasCases = true))
        assertTrue(IndexBuilder.shouldIndex("ČSN", 100, isNotAWord = false, isOffensive = false,
            blockOffensive = false, scriptHasCases = false))
    }

    /**
     * Review: the walk built an unbounded list of every word and sorted it, so a million-word
     * dictionary peaked at tens of megabytes against a 30 MB budget — and the `Throwable` catch
     * turned the resulting OOM into "swipe typing silently never works". Only `cap` words are
     * ever live now.
     */
    @Test fun theBoundedCollectorKeepsOnlyTheCapMostProbable() {
        val collector = IndexBuilder.BoundedTop(cap = 100)
        for (i in 1..10_000) collector.add("w$i", i)
        val kept = collector.result()
        assertEquals(100, kept.size)
        assertEquals("w10000", kept.first().word)
        assertEquals(1f, kept.first().prior)
        assertTrue(kept.none { it.word == "w1" })
    }

    @Test fun theBoundedCollectorHandlesFewerWordsThanTheCap() {
        val collector = IndexBuilder.BoundedTop(cap = 100)
        collector.add("one", 5)
        assertEquals(listOf("one"), collector.result().map { it.word })
    }

    @Test fun anEmptySourceGivesNoWords() {
        assertTrue(IndexBuilder.fromProbabilities(emptyList(), cap = 10).isEmpty())
    }

    /**
     * The same pipeline over a real word list with real probabilities. A binary `.dict` cannot be
     * opened without the native library — this project's own `DictionaryTest` says so — but the
     * combined format reads in pure Kotlin, and it is the same (word, probability) pairs the
     * dictionary walk produces.
     */
    @Test fun aRealWordListBuildsAnIndex() {
        val dict = DictIO.readCombinedDictionary("src/test/resources/somelist.combined")
        val words = dict.map { it.mWord to it.probability }
        val index = IndexBuilder.merge(listOf(IndexBuilder.fromProbabilities(words, cap = 20)))
        assertEquals(20, index.words.size)
        assertTrue(index.words.all { it.prior in 0f..1f })
        // asserted against the data rather than against a remembered word
        assertEquals(words.maxByOrNull { it.second }!!.first, index.words.first().word)
        assertEquals(1f, index.words.first().prior)
    }
}
