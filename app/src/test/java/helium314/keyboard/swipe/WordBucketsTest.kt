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
    /** h e y o l in a row, ten wide: h at 5, e at 15, y at 25, o at 35, l at 45. */
    private val map = KeyMap(listOf(
        KeyRect(0, 0, 10, 10) to listOf("h"),
        KeyRect(10, 0, 10, 10) to listOf("e"),
        KeyRect(20, 0, 10, 10) to listOf("y"),
        KeyRect(30, 0, 10, 10) to listOf("o"),
        KeyRect(40, 0, 10, 10) to listOf("l"),
    ))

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
        assertEquals(listOf("hey", "hoy"), bucket.words.map { it.word })
    }

    /**
     * The gates look a character up through [KeyMap], which lowercases. A bucket keyed on the
     * word's own case would send `Prague` to a bucket no gate ever tests, and the word would
     * silently never be a candidate.
     */
    @Test fun aCapitalisedWordIsBucketedUnderTheLowercaseLetters() {
        val buckets = WordBuckets(WordIndex(listOf(IndexedWord("Hey", 0.9f))))
        assertEquals("Hey", buckets.byFirstThenLast.getValue('h').getValue('y').words.single().word)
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

    /**
     * How long a perfect trace of each word would be — the one thing the length gate needs, and a
     * constant of the word and the layout, never of the stroke. It was being recomputed with a
     * `sqrt` per letter for every word in a surviving letter group, on every gesture, which the
     * sample-count sweep showed to be the larger half of the p95 at full vocabulary.
     *
     * `hey` on a row of ten-wide keys is h->e->y, two hops of ten.
     */
    @Test fun aBucketKnowsHowLongAPerfectTraceOfEachWordIs() {
        val bucket = WordBuckets(index).byFirstThenLast.getValue('h').getValue('y')
        assertEquals(listOf("hey", "hoy"), bucket.words.map { it.word })
        assertEquals(20f, bucket.idealLengths(map)[0], "hey: h->e->y, two hops of ten")
        assertEquals(40f, bucket.idealLengths(map)[1], "hoy: h->o is three keys, then o->y back one")
    }

    /**
     * And it has to notice a different layout. The cache is the point of the change, so a stale one
     * is the failure it invites: the gate would judge a stroke against distances from a keyboard
     * that is no longer on screen — a different size, a split, one-handed mode.
     */
    @Test fun aDifferentLayoutRecomputesThem() {
        val wide = KeyMap(listOf(
            KeyRect(0, 0, 40, 40) to listOf("h"),
            KeyRect(40, 0, 40, 40) to listOf("e"),
            KeyRect(80, 0, 40, 40) to listOf("y"),
            KeyRect(120, 0, 40, 40) to listOf("o"),
            KeyRect(160, 0, 40, 40) to listOf("l"),
        ))
        val bucket = WordBuckets(index).byFirstThenLast.getValue('h').getValue('y')
        assertEquals(20f, bucket.idealLengths(map)[0])
        assertEquals(80f, bucket.idealLengths(wide)[0])
        assertEquals(20f, bucket.idealLengths(map)[0], "and back again")
    }

    /** A word the layout cannot spell has no trace length. The traversal gate rejects it first, so
     *  this only has to be harmless rather than meaningful. */
    @Test fun aWordTheLayoutCannotSpellHasNoTraceLength() {
        val cyrillic = WordBuckets(WordIndex(listOf(IndexedWord("жена", 0.5f))))
        val bucket = cyrillic.byFirstThenLast.getValue('ж').getValue('а')
        assertTrue(bucket.idealLengths(map)[0].isNaN())
    }

    /** Priors come along untouched: bucketing is a seek order, not a re-ranking. */
    @Test fun bucketingKeepsEachWordsPrior() {
        val buckets = WordBuckets(index)
        val all = buckets.byFirstThenLast.values.flatMap { byLast -> byLast.values.flatMap { it.words } }
        assertEquals(0.7f, all.single { it.word == "hello" }.prior)
    }
}
