// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The index grouped by the two letters the cheap gates test.
 *
 * Measured on 586 million gesture-word pairs, the first-key gate removes 87 % of the index and the
 * last-key gate another 10 % — but both earn that by walking every word, at 45-52 ns each, which is
 * the dominant cost of a decode and grows with the vocabulary. Both gates depend only on a word's
 * first and last letter, so one test per letter answers for every word that starts or ends with it.
 */
class WordBucketsTest {
    private val index = WordIndex(listOf(
        IndexedWord("hey", 0.9f), IndexedWord("hoy", 0.8f),
        IndexedWord("hello", 0.7f), IndexedWord("yell", 0.6f),
        IndexedWord("h", 0.5f),
    ))

    @Test fun everyWordIsEitherBucketedOrCountedTooShort() {
        val buckets = WordBuckets(index)
        assertEquals(index.words.size, buckets.size + buckets.tooShort)
    }

    @Test fun aOneLetterWordIsTooShortAndNeverBucketed() {
        val buckets = WordBuckets(index)
        assertEquals(1, buckets.tooShort)
        assertTrue(buckets.byFirstThenLast['h']?.containsKey('h') != true)
    }

    /** Words sharing both end letters share a bucket, which is what makes one test answer for all
     *  of them: `hey` and `hoy` differ only in the middle. */
    @Test fun wordsWithTheSameEndLettersShareABucket() {
        val bucket = WordBuckets(index).byFirstThenLast.getValue('h').getValue('y')
        assertEquals(listOf("hey", "hoy"), bucket.map { it.word })
    }

    /**
     * The gates look a character up through [KeyMap], which lowercases. A bucket keyed on the
     * word's own case would send `Prague` to a bucket no gate ever tests, and the word would
     * silently never be a candidate.
     */
    @Test fun aCapitalisedWordIsBucketedUnderTheLowercaseLetters() {
        val buckets = WordBuckets(WordIndex(listOf(IndexedWord("Hey", 0.9f))))
        assertEquals("Hey", buckets.byFirstThenLast.getValue('h').getValue('y').single().word)
    }

    /**
     * Each first-letter group knows its own total. A rejected group has to be *counted* for the
     * stage histogram, and summing its sub-buckets on every rejection would put per-decode work
     * back into the path that bucketing exists to empty.
     */
    @Test fun eachFirstLetterGroupKnowsHowManyWordsItHolds() {
        val buckets = WordBuckets(index)
        assertEquals(3, buckets.sizeByFirst.getValue('h'))
        assertEquals(1, buckets.sizeByFirst.getValue('y'))
        assertEquals(buckets.size, buckets.sizeByFirst.values.sum())
    }

    /** Priors come along untouched: bucketing is a seek order, not a re-ranking. */
    @Test fun bucketingKeepsEachWordsPrior() {
        val buckets = WordBuckets(index)
        val all = buckets.byFirstThenLast.values.flatMap { it.values.flatten() }
        assertEquals(0.7f, all.single { it.word == "hello" }.prior)
    }
}
