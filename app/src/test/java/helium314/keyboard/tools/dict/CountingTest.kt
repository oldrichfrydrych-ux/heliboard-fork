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

    // FusionDictionary.add drops a word at length >= DICTIONARY_MAX_WORD_LENGTH (48), so a token of
    // exactly 48 that we keep is emitted and then never added -- a bigram=<it> whose target has no
    // word= node, which is the dangling reference Ver2DictEncoder.writeBigrams dereferences.
    @Test fun tokensOfExactly48CodePointsAreDropped() {
        val exactly48 = "a".repeat(48)
        val counts = Counting.count(sequenceOf("ahoj $exactly48 svete"), minCount = 1)
        assertFalse(exactly48 in counts.unigrams, "a 48-character token survived the filter")
        assertFalse(
            "svete" in counts.bigrams["ahoj"].orEmpty(),
            "the dropped token did not break the run of words: ${counts.bigrams["ahoj"]}",
        )
    }

    // A token thrown away interrupts the run of words whether or not any letter was in it. Subtitles
    // are full of numbers, timecodes and note glyphs standing between words that were never adjacent.
    @Test fun aNonWordTokenBetweenWordsBreaksTheRun() {
        val counts = Counting.count(sequenceOf("Je mi 25 let", "nazdar \u266a svete"), minCount = 1)
        assertFalse(
            "let" in counts.bigrams["mi"].orEmpty(),
            "a number bridged two words: ${counts.bigrams["mi"]}",
        )
        assertFalse(
            "svete" in counts.bigrams["nazdar"].orEmpty(),
            "a note glyph bridged two words: ${counts.bigrams["nazdar"]}",
        )
    }

    // But punctuation standing on its own is not content: the words around it really were adjacent.
    @Test fun detachedPunctuationDoesNotBreakTheRun() {
        val counts = Counting.count(sequenceOf("ahoj - svete", "dobry , den"), minCount = 1)
        assertTrue("svete" in counts.bigrams["ahoj"].orEmpty(), "a dialogue dash broke the run")
        assertTrue("den" in counts.bigrams["dobry"].orEmpty(), "a detached comma broke the run")
    }
}
