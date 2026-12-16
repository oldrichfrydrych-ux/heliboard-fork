// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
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

    /**
     * A letter with no key on this layout was certainly never traversed, so the traversal gate
     * answers for it and the old separate coverage walk is gone. The two cheap lookups still go
     * first: this gate walks every letter.
     */
    @Test fun aWordWithAnInteriorLetterOffTheLayoutStopsAtTheTraversalGate() {
        assertEquals(
            PruneStage.NOT_TRAVERSED,
            SwipeDecoder(index, tuning = strict).stageFor("hxy", map, pathThrough("hey")),
        )
    }

    /** `NOT_COVERED` keeps its own meaning: a *first or last* letter with no key, which is decided
     *  before any per-word work and rejects its whole letter group at once. */
    @Test fun aWordStartingWithALetterOffTheLayoutStopsAtTheCoverageGate() {
        assertEquals(PruneStage.NOT_COVERED, SwipeDecoder(index).stageFor("жey", map, pathThrough("hey")))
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

    // ------- how finely the path is sampled -------

    /**
     * Every channel and the ideal-path fill are linear in the sample count, so after the allocation
     * fix it is the only dial that cuts the gates and the scorer together — and 64 was a starting
     * value nobody had measured. The harness can only price it if the decoder takes it.
     */
    @Test fun aCoarserSampleCountStillDecodesTheRightWord() {
        val decoded = SwipeDecoder(index, sampleCount = 8).decode(pathThrough("hey"), map)
        assertEquals("hey", decoded.first().word)
    }

    /** And it has to be the count actually used: too few points to be a path at all decodes to
     *  nothing, which a hardcoded 64 would quietly ignore. */
    @Test fun aSampleCountTooSmallToBeAPathDecodesToNothing() {
        assertTrue(SwipeDecoder(index, sampleCount = 1).decode(pathThrough("hey"), map).isEmpty())
    }

    // ------- the stroke's own path as a gate -------

    /**
     * The gate with no forgiveness and a radius inside this layout's key spacing, which is what
     * the gate *mechanically is*. The shipped default is deliberately looser on both counts —
     * radius 1.2, one missed letter forgiven — because that is what the recorded gestures measured
     * out; see [theDefaultForgivesOneMissedLetterButNotTwo].
     */
    private val strict = PruneTuning(traversedKeyRadius = 0.9f, traversedMisses = 0)

    /**
     * The gate the latency tail needed. `hoy` and `hey` share both end letters, so no amount of
     * bucketing or end-point testing separates them — only the stroke's own path does, and a trace
     * of `hey` never goes near `o`.
     */
    @Test fun aWordWhoseMiddleLetterTheStrokeMissedIsPruned() {
        val both = WordIndex(listOf(IndexedWord("hey", 0.5f), IndexedWord("hoy", 0.5f)))
        val decoded = SwipeDecoder(both, tuning = strict).decode(pathThrough("hey"), map)
        assertEquals(listOf("hey"), decoded.map { it.word })
    }

    @Test fun theStageSaysTheStrokeNeverWentThere() {
        assertEquals(
            PruneStage.NOT_TRAVERSED,
            SwipeDecoder(index, tuning = strict).stageFor("hoy", map, pathThrough("hey")),
        )
    }

    /**
     * And the default's forgiveness, which is the whole reason this gate is shippable: demanding
     * every letter cost a third of the correct answers on recorded gestures. One letter the stroke
     * never went near is a rounded corner; two is a different word.
     */
    @Test fun theDefaultForgivesOneMissedLetterButNotTwo() {
        val decoder = SwipeDecoder(index)
        val path = pathThrough("hey")
        assertNotEquals(PruneStage.NOT_TRAVERSED, decoder.stageFor("hly", map, path))
        assertEquals(PruneStage.NOT_TRAVERSED, decoder.stageFor("hlly", map, path))
    }

    /**
     * The gate's one unforgivable error is rejecting a word that really was swiped, so a human
     * trace — corners rounded off, which is what a finger does — has to survive it.
     */
    @Test fun aRoundedTraceOfALongWordIsNotRejectedByTheTraversalGate() {
        val words = WordIndex(listOf(IndexedWord("hoyelleyho", 0.9f)))
        assertEquals(
            PruneStage.SURVIVED,
            SwipeDecoder(words).stageFor("hoyelleyho", map, roundedPathThrough("hoyelleyho")),
        )
    }

    /**
     * Tuning is the harness's job, so every constant has to be reachable from it — and the radius
     * is the gate's whole behaviour: the same word and the same stroke, rejected at the default and
     * waved through once the radius reaches the next key along. (No radius above zero rejects a
     * *perfect* trace, which passes exactly through every key centre; only a real one can.)
     */
    @Test fun theTraversalRadiusIsWhatDecidesTheVerdict() {
        val path = pathThrough("hey")
        val tight = PruneTuning(traversedKeyRadius = 0.5f, traversedMisses = 0)
        val loose = PruneTuning(traversedKeyRadius = 3f, traversedMisses = 0)
        assertEquals(PruneStage.NOT_TRAVERSED,
            SwipeDecoder(index, tuning = tight).stageFor("hoy", map, path))
        assertEquals(PruneStage.SURVIVED,
            SwipeDecoder(index, tuning = loose).stageFor("hoy", map, path))
    }

    // ------- the gates are tested per letter, not per word -------

    /** Thirty distinct words, every one of them `h...y`. */
    private val manyHtoY = WordIndex(
        listOf("ho", "he", "hl", "hy", "hoe").flatMap { stem ->
            (1..6).map { IndexedWord("h" + stem.repeat(it) + "y", 0.5f) }
        }
    )

    /**
     * The whole point of bucketing. Both key gates read nothing but a word's first and last letter,
     * so an index where every word shares both needs **two** distance tests, not two per word —
     * and the count must not grow with the vocabulary, because that growth is what put the 150 000
     * word cap out of reach.
     */
    @Test fun theKeyGatesCostOneTestPerLetterNotOnePerWord() {
        val work = SwipeDecoder(manyHtoY).pruneWork(pathThrough("hey"), map)
        assertTrue(manyHtoY.words.size > 20, "the index has to be big enough to tell the two apart")
        assertEquals(2, work.keyTests)
    }

    /** A letter the layout cannot produce costs no distance test at all: there is nothing to
     *  measure to, and the whole group goes out together. */
    @Test fun aGroupStartingWithALetterOffTheLayoutCostsNoTest() {
        val cyrillic = WordIndex(listOf(IndexedWord("жена", 0.9f), IndexedWord("жило", 0.8f)))
        val work = SwipeDecoder(cyrillic).pruneWork(pathThrough("hey"), map)
        assertEquals(0, work.keyTests)
        assertEquals(2, work.stages.getValue(PruneStage.NOT_COVERED))
    }

    /**
     * Bucketing is a seek order, nothing else: it must classify every word exactly as the
     * word-by-word gate does. The oracle is [SwipeDecoder.stageFor], whose verdict at each stage is
     * pinned by the six tests above — so this compares the fast path against the slow one rather
     * than against my arithmetic.
     */
    @Test fun theBucketedWalkClassifiesEveryWordAsTheWordByWordGateDoes() {
        val mixed = WordIndex(listOf(
            IndexedWord("hey", 0.9f), IndexedWord("hoy", 0.8f), IndexedWord("hello", 0.7f),
            IndexedWord("yell", 0.6f), IndexedWord("h", 0.5f), IndexedWord("heel", 0.5f),
            IndexedWord("hxy", 0.4f), IndexedWord("жена", 0.4f), IndexedWord("heyeyeyey", 0.3f),
            IndexedWord("Hey", 0.3f), IndexedWord("oy", 0.2f), IndexedWord("lo", 0.2f),
            IndexedWord("hoyelleyho", 0.1f), IndexedWord("he", 0.1f), IndexedWord("yo", 0.1f),
        ))
        val decoder = SwipeDecoder(mixed)
        for (path in listOf(pathThrough("hey"), pathThrough("hello"), roundedPathThrough("hello"))) {
            val fast = decoder.pruneHistogram(path, map).filterValues { it > 0 }
            val slow = mixed.words.groupingBy { decoder.stageFor(it.word, map, path) }.eachCount()
            assertEquals(slow, fast)
        }
    }

    /**
     * Bucketing changed which of two exactly-tied words came first, because ranking fell back to
     * the order the index happened to be walked in — a replay's top-1 moved by half a point on
     * nothing but that. `hello` and `helo` are a genuine exact tie: a doubled letter adds a
     * zero-length segment, so their ideal paths are identical, and with equal priors so are their
     * scores. The prior is already inside the score, so spelling is what is left to break the tie.
     */
    @Test fun twoExactlyTiedWordsRankTheSameWhicheverOrderTheIndexHoldsThem() {
        val path = pathThrough("hello")
        val one = SwipeDecoder(WordIndex(listOf(
            IndexedWord("hello", 0.5f), IndexedWord("helo", 0.5f)))).decode(path, map)
        val other = SwipeDecoder(WordIndex(listOf(
            IndexedWord("helo", 0.5f), IndexedWord("hello", 0.5f)))).decode(path, map)
        assertEquals(2, one.size)
        assertEquals(one[0].score, one[1].score, "the premise is an exact tie")
        assertEquals(one.map { it.word }, other.map { it.word })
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

    /**
     * The decoder needs a floor of its own, because nothing downstream has one.
     *
     * A ruling once claimed a bad decode would be "rejected by the gates or the strip's
     * threshold". It cannot be: a decoder score maps to `0..1_000_000` and the strip drops only
     * what is below `-2_000_000_000`, so **nothing a swipe produces is ever suppressed** on the way
     * out. A scribble whose two ends happen to sit near some word's first and last keys would
     * otherwise insert that word.
     */
    @Test fun aCandidateBelowTheMinimumScoreIsNotOffered() {
        val threeKeys = KeyMap(listOf(
            KeyRect(0, 0, 10, 10) to listOf("h"),
            KeyRect(10, 0, 10, 10) to listOf("e"),
            KeyRect(20, 0, 10, 10) to listOf("y"),
        ))
        val justHey = WordIndex(listOf(IndexedWord("hey", 0.5f)))
        val path = SwipeScorer.idealPath("hey", threeKeys)!!
        val scored = SwipeDecoder(justHey).decode(path, threeKeys).first().score

        val demanding = PruneTuning(minimumScore = scored + 0.01f)
        assertTrue(SwipeDecoder(justHey, tuning = demanding).decode(path, threeKeys).isEmpty())
        val lenient = PruneTuning(minimumScore = scored - 0.01f)
        assertFalse(SwipeDecoder(justHey, tuning = lenient).decode(path, threeKeys).isEmpty())
    }
}
