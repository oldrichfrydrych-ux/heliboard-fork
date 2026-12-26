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
 * million-word Czech dictionary inside the memory budget; the per-dictionary prior is what stops one
 * language swamping the other, because `WordProperty.probability` is only normalised *within* its
 * own dictionary.
 */
class IndexBuilderTest {
    /** Review Focus: the cap is what keeps a million-word dictionary inside the memory budget. */
    @Test fun theCapKeepsTheMostProbableWords() {
        val words = (1..100).map { "w$it" to it }
        val kept = IndexBuilder.BoundedTop(10).apply { words.forEach { add(it.first, it.second) } }.kept()
        assertEquals(10, kept.size)
        assertEquals("w100", kept.first().first)
        assertTrue(kept.none { it.first == "w1" })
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
        val kept = collector.kept()
        assertEquals(100, kept.size)
        assertEquals("w10000", kept.first().first)
        assertTrue(kept.none { it.first == "w1" })
    }

    @Test fun theBoundedCollectorHandlesFewerWordsThanTheCap() {
        val collector = IndexBuilder.BoundedTop(cap = 100)
        collector.add("one", 5)
        assertEquals(listOf("one"), collector.kept().map { it.first })
    }

    @Test fun anEmptySourceGivesNoWords() {
        assertTrue(IndexBuilder.BoundedTop(10).kept().isEmpty())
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
        val index = SourcedIndex.of(listOf(SourceWords("en", words)), WordPrior.SHIPPED, cap = 20).index(WordPrior.SHIPPED)
        assertEquals(20, index.words.size)
        assertTrue(index.words.all { it.prior in 0f..1f })
        // asserted against the data rather than against a remembered word
        assertEquals(words.maxByOrNull { it.second }!!.first, index.words.first().word)
        assertEquals(1f, index.words.first().prior)
    }

    /**
     * Which words survive the cap must not depend on heap layout.
     *
     * The Czech dictionary has about **253 distinct probability values across 3.15 million words**,
     * so at the 100 000-word cap the cut is almost entirely ties — and `BoundedTop` compared on
     * probability alone, leaving the eviction order to `PriorityQueue`'s internals. Two builds of
     * the same dictionary could keep different vocabularies, which makes the measured recall
     * figures unreproducible and "the same index" meaningless.
     */
    @Test fun theSameWordsAtTheSameProbabilityAlwaysSurviveTheCap() {
        val words = (1..200).map { "w%03d".format(it) to 7 } // every probability identical
        val forward = IndexBuilder.BoundedTop(10).apply { words.forEach { add(it.first, it.second) } }
        val backward = IndexBuilder.BoundedTop(10)
            .apply { words.reversed().forEach { add(it.first, it.second) } }
        assertEquals(forward.kept().map { it.first }, backward.kept().map { it.first })
    }

    /**
     * Reproducible is not enough — it must not be reproducibly biased against Czech.
     *
     * Breaking ties on the word itself orders by UTF-16 code unit, and every Czech diacritic sits
     * above `z`: á U+00E1, č U+010D, ě U+011B, ř, š, ť, ů, ž. Since the cut at the cap is almost
     * all ties, that would evict every word whose first differing character is a diacritic, in a
     * vocabulary built mainly for Czech. The old heap order was arbitrary but even-handed; a fix
     * that made it deterministic *and* skewed would be worse than what it replaced.
     */
    @Test fun theTieBreakDoesNotEvictEveryAccentedWord() {
        val top = IndexBuilder.BoundedTop(50)
        (0..49).forEach { top.add("a%02d".format(it), 7) }
        (0..49).forEach { top.add("ž%02d".format(it), 7) }
        val kept = top.kept().map { it.first }
        assertTrue(kept.any { it.startsWith("a") }, "no plain word survived")
        assertTrue(kept.any { it.startsWith("ž") }, "every accented word was evicted")
    }

    /** A higher probability still wins over any tie-break. */
    @Test fun probabilityStillOutranksTheWord() {
        val top = IndexBuilder.BoundedTop(2)
        top.add("zulu", 200)
        top.add("alpha", 3)
        top.add("bravo", 100)
        assertEquals(listOf("zulu", "bravo"), top.kept().map { it.first })
    }
}
