// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The decoder end to end, on a layout small enough to reason about.
 *
 * Most of these tests are about **pruning**, because pruning is what buys the 50 ms budget: a word
 * that cannot plausibly be what was swiped is never scored at all. The rest check that a path
 * which is not a gesture, and an index that is not there, both produce nothing rather than a
 * guess.
 */
class SwipeDecoderTest {
    /** h e y o l in a row, ten wide: h at 5, e at 15, y at 25, o at 35, l at 45. */
    private val map = KeyMap(listOf(
        KeyRect(0, 0, 10, 10) to listOf("h"),
        KeyRect(10, 0, 10, 10) to listOf("e"),
        KeyRect(20, 0, 10, 10) to listOf("y"),
        KeyRect(30, 0, 10, 10) to listOf("o"),
        KeyRect(40, 0, 10, 10) to listOf("l"),
    ))
    private val index = WordIndex(listOf(
        IndexedWord("hello", 0.9f), IndexedWord("hey", 0.8f),
        IndexedWord("he", 0.7f), IndexedWord("yell", 0.4f),
    ))

    /** A perfect trace of a word, which is what the ideal path is. */
    private fun pathThrough(word: String) = SwipeScorer.idealPath(word, map)!!

    @Test fun aPathThroughAWordsKeysDecodesToThatWord() {
        assertEquals("hey", SwipeDecoder(index).decode(pathThrough("hey"), map).first().word)
    }

    @Test fun decodeReturnsAtMostMaxCandidatesInDescendingScore() {
        val out = SwipeDecoder(index).decode(pathThrough("hey"), map, max = 3)
        assertTrue(out.size <= 3)
        assertEquals(out.sortedByDescending { it.score }, out)
    }

    /** Pruning is what buys the 50 ms: a word starting nowhere near the path's start is not
     *  scored at all. */
    @Test fun aWordWhoseFirstKeyIsFarFromTheStartIsPruned() {
        assertTrue(SwipeDecoder(index).decode(pathThrough("hey"), map).none { it.word == "yell" })
    }

    @Test fun aWordFarTooLongForThePathIsPruned() {
        assertTrue(SwipeDecoder(index).decode(pathThrough("he"), map).none { it.word == "hello" })
    }

    /** Review Focus: a tap is not a gesture, and must not crash or guess. */
    @Test fun aTapDecodesToNothing() {
        assertTrue(SwipeDecoder(index).decode(listOf(SwipePoint(5f, 5f, 0)), map).isEmpty())
    }

    /** Review Focus: no index yet — the caller falls back, so this must be empty and quiet. */
    @Test fun anEmptyIndexDecodesToNothing() {
        assertTrue(SwipeDecoder(WordIndex.EMPTY).decode(pathThrough("hey"), map).isEmpty())
    }

    @Test fun aWordTheLayoutCannotSpellIsNeverACandidate() {
        val cyrillic = WordIndex(listOf(IndexedWord("жена", 0.9f)))
        assertTrue(SwipeDecoder(cyrillic).decode(pathThrough("hey"), map).isEmpty())
    }

    @Test fun aLongerWordDecodesFromItsOwnPath() {
        assertEquals("hello", SwipeDecoder(index).decode(pathThrough("hello"), map).first().word)
    }

    // ------- which gate did the work -------

    /**
     * Pruning is the whole latency argument, and "it prunes" is not a measurement. Each gate names
     * itself so a replay can say how much of the index each one actually removes — and so the
     * order, which is deliberate (one map lookup before the walk over every letter), is testable
     * rather than a comment.
     */
    @Test fun aWordShorterThanTwoLettersNeverReachesAGate() {
        assertEquals(PruneStage.TOO_SHORT, SwipeDecoder(index).stageFor("h", map, pathThrough("hey")))
    }

    @Test fun aWordStartingElsewhereStopsAtTheFirstKeyGate() {
        assertEquals(PruneStage.FIRST_KEY, SwipeDecoder(index).stageFor("yell", map, pathThrough("hey")))
    }

    /** `heel` ends on `l` at 45, two key widths past where the `hey` stroke stops. (`hello` would
     *  not do: it ends on `o`, which is inside the radius — it is the length gate that rejects it.) */
    @Test fun aWordEndingElsewhereStopsAtTheLastKeyGate() {
        assertEquals(PruneStage.LAST_KEY, SwipeDecoder(index).stageFor("heel", map, pathThrough("hey")))
    }

    /** Coverage runs third on purpose: it walks every letter, so the two cheap lookups go first. */
    @Test fun aWordWithALetterOffTheLayoutStopsAtTheCoverageGate() {
        assertEquals(PruneStage.NOT_COVERED, SwipeDecoder(index).stageFor("hxy", map, pathThrough("hey")))
    }

    @Test fun aWordFarTooLongForTheStrokeStopsAtTheLengthGate() {
        assertEquals(PruneStage.LENGTH, SwipeDecoder(index).stageFor("heyeyeyey", map, pathThrough("hey")))
    }

    @Test fun theSwipedWordSurvivesEveryGate() {
        assertEquals(PruneStage.SURVIVED, SwipeDecoder(index).stageFor("hey", map, pathThrough("hey")))
    }

    /** Every word is accounted for exactly once, or the shares a replay reports do not add up. */
    @Test fun thePruneHistogramAccountsForEveryWordInTheIndex() {
        val histogram = SwipeDecoder(index).pruneHistogram(pathThrough("hey"), map)
        assertEquals(index.words.size, histogram.values.sum())
    }

    // ------- paths that are not perfect -------

    /**
     * A human trace, modelled: the same path with its corners rounded off, which is what a finger
     * actually does and which makes the stroke *shorter* than the key-centre polyline.
     */
    private fun roundedPathThrough(word: String, passes: Int = 3): List<SwipePoint> {
        var points = SwipeScorer.idealPath(word, map, SwipePath.SAMPLE_COUNT)!!
        repeat(passes) {
            points = points.mapIndexed { i, point ->
                if (i == 0 || i == points.lastIndex) point else SwipePoint(
                    x = (points[i - 1].x + point.x + points[i + 1].x) / 3f,
                    y = (points[i - 1].y + point.y + points[i + 1].y) / 3f,
                    millis = point.millis,
                )
            }
        }
        return points
    }

    /**
     * Review: every test here fed the decoder a mathematically perfect template, so the pruning
     * gates were never exercised with any error at all — and the length gate was an absolute two
     * key widths whatever the word's length. A long word's rounded corners cost several key
     * widths, so genuine traces of it were pruned away and the word simply never appeared.
     */
    @Test fun aRoundedTraceOfALongWordStillSurvivesPruning() {
        val words = WordIndex(listOf(IndexedWord("hoyelleyho", 0.9f)))
        val decoded = SwipeDecoder(words).decode(roundedPathThrough("hoyelleyho"), map)
        assertTrue(decoded.any { it.word == "hoyelleyho" }, "a rounded trace was pruned away")
    }

    @Test fun aRoundedTraceStillRanksTheRightWordFirst() {
        assertEquals("hello", SwipeDecoder(index).decode(roundedPathThrough("hello"), map).first().word)
    }

    /** The gate has to stay a gate: a path nothing like the word is still rejected. */
    @Test fun aPathOfTheWrongLengthIsStillPruned() {
        val words = WordIndex(listOf(IndexedWord("hoyelleyho", 0.9f)))
        assertTrue(SwipeDecoder(words).decode(pathThrough("he"), map).isEmpty())
    }
}
