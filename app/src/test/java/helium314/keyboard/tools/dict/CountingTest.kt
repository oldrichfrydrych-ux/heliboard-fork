// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.tools.dict

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CountingTest {

    // The keys keep the corpus's own capitals: folding them is foldSentenceInitialCase's job, and it
    // needs counts over the whole corpus to tell a sentence start from a name.
    @Test fun sentenceBoundariesEndABigram() {
        val counts = Counting.count(sequenceOf("Ahoj. Jak se mas"), minCount = 1)
        assertFalse(
            "Jak" in counts.bigrams["Ahoj"].orEmpty(),
            "a bigram crossed a full stop: ${counts.bigrams["Ahoj"]}",
        )
        assertTrue("se" in counts.bigrams["Jak"].orEmpty(), "Jak->se went missing")
    }

    @Test fun tokensLongerThan48CodePointsAreDropped() {
        val long = "a".repeat(49)
        val counts = Counting.count(sequenceOf("ahoj $long svete"), minCount = 1)
        assertFalse(long in counts.unigrams, "a 49-character token survived")
        assertFalse(
            "a".repeat(48) in counts.unigrams,
            "the long token was truncated to the limit instead of dropped",
        )
    }

    @Test fun tokensWithNonCzechCharactersAreDropped() {
        val counts = Counting.count(
            sequenceOf("ahoj http://x.cz svete", "cau 12:30 svete", "nazdar \uD83D\uDE00 svete"),
            minCount = 1,
        )
        val kept = counts.unigrams.keys
        assertEquals(setOf("ahoj", "svete", "cau", "nazdar"), kept, "kept $kept")
    }

    @Test fun aSentenceInitialCapitalFoldsToLowerCase() {
        val counts = Counting.foldSentenceInitialCase(
            Counting.count(sequenceOf("Dobre rano. Dobre jitro"), minCount = 1),
            properNounRatio = 0.2,
        )
        assertTrue("dobre" in counts.unigrams, "kept ${counts.unigrams.keys}")
        assertFalse("Dobre" in counts.unigrams, "the capital survived")
        assertTrue("rano" in counts.bigrams["dobre"].orEmpty(), "the bigram did not move with it")
    }

    @Test fun aProperNounKeepsItsCapital() {
        // Praha appears mid-sentence more often than not, so it is a name, not a folded sentence start.
        val counts = Counting.foldSentenceInitialCase(
            Counting.count(
                sequenceOf("Praha je mesto", "ja znam Praha dobre", "my mame Praha radi"),
                minCount = 1,
            ),
            properNounRatio = 0.2,
        )
        assertTrue("Praha" in counts.unigrams, "kept ${counts.unigrams.keys}")
        assertFalse("praha" in counts.unigrams, "a name was folded to lower case")
    }

    @Test fun anAccentStrippedVariantOfACommonWordIsDropped() {
        val counts = Counting.dropAccentStrippedVariants(
            Counting.count(
                sequenceOf("prijdu zitra", "prijdu zítra", "prijdu zítra", "prijdu zítra"),
                minCount = 1,
            ),
        )
        assertTrue("zítra" in counts.unigrams, "the accented form went missing")
        assertFalse("zitra" in counts.unigrams, "the unaccented variant survived")
        assertFalse(
            "zitra" in counts.bigrams["prijdu"].orEmpty(),
            "the dropped word is still a bigram target: ${counts.bigrams["prijdu"]}",
        )
    }

    @Test fun aWordWithNoAccentedCounterpartIsKept() {
        val counts = Counting.dropAccentStrippedVariants(
            Counting.count(sequenceOf("ahoj svete"), minCount = 1),
        )
        assertTrue("ahoj" in counts.unigrams && "svete" in counts.unigrams, "kept ${counts.unigrams.keys}")
    }

    @Test fun countsBelowTheMinimumAreDropped() {
        val counts = Counting.count(sequenceOf("ahoj svete", "ahoj svete", "cau svete"), minCount = 2)
        assertTrue("ahoj" in counts.unigrams)
        assertFalse("cau" in counts.unigrams, "a word seen once survived minCount=2")
    }
}
