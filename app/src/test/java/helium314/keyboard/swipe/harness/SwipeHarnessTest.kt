// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import com.github.luben.zstd.ZstdOutputStream
import helium314.keyboard.swipe.IndexedWord
import helium314.keyboard.swipe.PruneStage
import helium314.keyboard.swipe.PruneTuning
import helium314.keyboard.swipe.ScoreWeights
import helium314.keyboard.swipe.SwipeDecoder
import helium314.keyboard.swipe.WordBuckets
import helium314.keyboard.swipe.WordIndex
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The harness, on a fixture of two recorded gestures.
 *
 * One is labelled and traces `hey` across three keys; the other has no target word, which is what
 * a background-mode recording looks like. The second must be skipped rather than counted as a
 * miss, or every number the harness reports is wrong in the same direction.
 */
class SwipeHarnessTest {
    private val records = SwipeHarness.parse(File("src/test/resources/swipe/fixture.json").readText())

    private fun indexOf(vararg words: String) =
        WordIndex(words.map { IndexedWord(it, 0.9f) })

    /**
     * Review: nothing in this suite could tell top-1 from top-3 — one labelled record and a
     * one-word index made them equal in every reachable state, so swapping the two counters
     * passed. On a three-key row, `hy` and `hey` trace the identical straight line, so the prior
     * alone separates them: give the decoy the higher prior and the target lands second.
     */
    @Test fun theReportSeparatesTopOneFromTopThree() {
        val index = WordIndex(listOf(IndexedWord("hy", 0.9f), IndexedWord("hey", 0.4f)))
        val report = SwipeHarness.run(records, SwipeDecoder(index), index)
        assertEquals(0f, report.top1)
        assertEquals(1f, report.top3)
    }

    /**
     * Review: a background-mode record's target word is whatever engine produced it — upstream
     * adjusts it to the matching suggestion — so counting those measures agreement with the
     * closed library rather than correctness. Olda's recorded decision was to use active mode
     * precisely to avoid that.
     */
    @Test fun aBackgroundRecordIsNotCountedAsGroundTruth() {
        val index = indexOf("hey")
        val report = SwipeHarness.run(records, SwipeDecoder(index), index)
        assertEquals(1, report.samples)
        assertEquals(2, report.skipped)
    }

    /** A budget is about the worst decode during a gesture, not the typical one. */
    @Test fun theReportCarriesATailNotJustAMedian() {
        val index = indexOf("hey")
        val report = SwipeHarness.run(records, SwipeDecoder(index), index)
        assertTrue(report.p95Micros >= report.medianMicros)
        assertTrue(report.maxMicros >= report.p95Micros)
    }

    /**
     * The gesture-data project's README warns that "some gestures use 2+ pointers acting as input
     * simultaneously". Mapping every point regardless of pointer turns two fingers into a zigzag
     * across the keyboard, which is neither gesture and would be scored as if it were one.
     */
    @Test fun aTwoPointerGestureKeepsOnlyTheFirstPointersPath() {
        val record = RecordedGesture(
            targetWord = "hey",
            gesture = listOf(
                RecordedPoint(0, 5, 5, 0), RecordedPoint(1, 300, 90, 5),
                RecordedPoint(0, 15, 5, 50), RecordedPoint(1, 310, 95, 55),
                RecordedPoint(0, 25, 5, 100),
            ),
            keyboardInfo = records.first().keyboardInfo,
            activeMode = true,
        )
        assertEquals(listOf(5f, 15f, 25f), record.points().map { it.x })
    }

    /**
     * The gesture-data project ships every batch zstd-compressed, and the batches are large enough
     * that expanding them on disk to read them once is the wrong trade. Reading the compressed file
     * directly is also what keeps the data out of the repo: nothing is ever written next to it.
     */
    @Test fun aZstdCompressedBatchIsReadWithoutExpandingItOnDisk() {
        val raw = File("src/test/resources/swipe/fixture.json").readText()
        val compressed = File.createTempFile("swipe-batch", ".json.zst")
        compressed.deleteOnExit()
        ZstdOutputStream(compressed.outputStream()).use { it.write(raw.toByteArray()) }
        assertTrue(compressed.length() > 0)

        val parsed = parseZstBatch(compressed)
        assertEquals(records.size, parsed.size)
        assertEquals("hey", parsed.first().targetWord)
    }

    /**
     * A recorded batch has to supply its own vocabulary: a `.dict` cannot be opened on the JVM, so
     * the index for a replay comes from the recording. Every target word must be in it — a target
     * the index does not contain is a guaranteed miss that says nothing about the decoder — and the
     * engine's own suggestions come in as distractors, which is the hard case: those are exactly
     * the words another decoder thought these gestures might be.
     */
    @Test fun anIndexBuiltFromABatchHoldsItsTargetsAndItsSuggestions() {
        val index = SwipeHarness.indexFrom(records, uniformPrior = true)
        assertEquals(setOf("hey", "hy", "eh"), index.words.map { it.word }.toSet())
    }

    /** With the prior switched off every word carries the same one, so a replay measures shape and
     *  location alone rather than a frequency count of this particular recording. */
    @Test fun aUniformPriorGivesEveryWordTheSamePrior() {
        val index = SwipeHarness.indexFrom(records, uniformPrior = true)
        assertEquals(1, index.words.map { it.prior }.distinct().size)
    }

    /** And with it on, the word the batch mentions most often outranks the one it mentions once. */
    @Test fun aFrequencyPriorRanksTheCommonerWordAbove() {
        val index = SwipeHarness.indexFrom(records, uniformPrior = false)
        val byWord = index.words.associate { it.word to it.prior }
        assertTrue(byWord.getValue("hey") > byWord.getValue("eh"))
    }

    /**
     * One key map per distinct recorded layout, not one per gesture.
     *
     * A live keyboard builds its key map when the layout changes — a rotation, a split, a height
     * change — and keeps it for every stroke after. Rebuilding it per record misrepresented that,
     * and it defeated anything cached per layout: the ideal-path lengths were recomputed for every
     * gesture and the cache measured as a *slowdown*. The fixture's three records share one
     * geometry in two cases and differ in the third.
     */
    @Test fun oneKeyMapIsBuiltPerDistinctRecordedLayout() {
        val maps = KeyMaps()
        val built = records.map { maps.of(it) }
        assertSame(built[1], built[2], "two records with the same geometry share a key map")
        assertEquals(2, maps.size, "and a different geometry gets its own")
    }

    // ------- what pruning removes -------

    /** Every word, for every gesture, lands in exactly one stage — otherwise the shares the
     *  measurement reports are not shares of anything. */
    @Test fun thePruneReportAccountsForEveryWordOfEveryGesture() {
        val index = SwipeHarness.indexFrom(records, uniformPrior = true)
        val report = SwipeHarness.prune(records, SwipeDecoder(index), index)
        assertEquals(1, report.gestures)
        assertEquals(report.gestures.toLong() * index.words.size, report.stages.values.sum())
    }

    /**
     * Review of the earlier harness caught two counters that could be swapped without a test
     * noticing. The survivor distribution and the SURVIVED stage are two routes to the same
     * number, so on a single gesture they must agree exactly.
     */
    @Test fun theSurvivorCountAgreesWithTheSurvivedStage() {
        val index = SwipeHarness.indexFrom(records, uniformPrior = true)
        val one = records.filter { it.activeMode && !it.targetWord.isNullOrEmpty() }
        val report = SwipeHarness.prune(one, SwipeDecoder(index), index)
        assertEquals(report.stages.getValue(PruneStage.SURVIVED), report.survivorsMedian.toLong())
    }

    /**
     * The gate walk is timed separately from the whole decode, because that split is the decision:
     * if the gates alone eat the budget then no amount of scoring work helps and the index cap is
     * the lever, and if they are cheap the weights are free to get more expensive.
     */
    @Test fun thePruneReportTimesTheGateWalkAsATail() {
        val index = SwipeHarness.indexFrom(records, uniformPrior = true)
        val report = SwipeHarness.prune(records, SwipeDecoder(index), index)
        assertTrue(report.p95Micros >= report.medianMicros)
    }

    /**
     * The cost of the two key gates is now a count of distance tests, not a count of words, and
     * that is the number the bucketing work was for — so a replay has to report it or the gain is
     * invisible. One test per letter means a median far below the index size.
     */
    @Test fun thePruneReportSaysHowManyDistanceTestsTheKeyGatesCost() {
        val index = SwipeHarness.indexFrom(records, uniformPrior = true)
        val report = SwipeHarness.prune(records, SwipeDecoder(index), index)
        // One test per first letter, at most one more per first-and-last pair, and never per word.
        // On an index this small that ceiling is above the word count; on a real one it is far below.
        val buckets = WordBuckets(index)
        val ceiling = buckets.byFirstThenLast.size + buckets.byFirstThenLast.values.sumOf { it.size }
        assertTrue(report.keyTestsMedian in 1..ceiling, "${report.keyTestsMedian} > $ceiling")
    }

    @Test fun aPruneReportOverNoGesturesReportsNothingRatherThanDividingByZero() {
        val index = SwipeHarness.indexFrom(records, uniformPrior = true)
        val report = SwipeHarness.prune(emptyList(), SwipeDecoder(index), index)
        assertEquals(0, report.gestures)
        assertEquals(0, report.survivorsMax)
    }

    @Test fun theRecordedFormatParses() {
        assertEquals(3, records.size)
        assertEquals("hey", records.first().targetWord)
        assertEquals(3, records.first().keyboardInfo.keys.size)
    }

    @Test fun aRecordsKeyboardBecomesAKeyMap() {
        assertNotNull(records.first().keyMap().centreOf('h'))
        // the recorded key's popups come with it, so an accent resolves to its base key
        assertEquals(records.first().keyMap().centreOf('e'), records.first().keyMap().centreOf('ě'))
    }

    @Test fun aRecordWithNoTargetWordIsNotScored() {
        val index = indexOf("hey")
        assertEquals(1, SwipeHarness.run(records, SwipeDecoder(index), index).samples)
    }

    @Test fun theReportCountsTopOneAndTopThree() {
        val index = indexOf("hey")
        val report = SwipeHarness.run(records, SwipeDecoder(index), index)
        assertEquals(1f, report.top1)
        assertEquals(1f, report.top3)
        assertEquals(1, report.indexWords)
    }

    @Test fun aWrongDecodeCountsAgainstTopOne() {
        val index = indexOf("zzz")
        val report = SwipeHarness.run(records, SwipeDecoder(index), index)
        assertEquals(0f, report.top1)
        assertEquals(0f, report.top3)
    }

    @Test fun anEmptySetReportsNothingRatherThanDividingByZero() {
        val index = indexOf("hey")
        assertEquals(0, SwipeHarness.run(emptyList(), SwipeDecoder(index), index).samples)
    }

    /** The grid is read as a table, so the rows have to arrive in the grid's own order and say
     *  which point each one is. A sweep that reordered or relabelled them would be unreadable
     *  rather than wrong, which is worse. */
    @Test fun theSweepReturnsOneRowPerGridPointInOrder() {
        val grid = listOf(
            ScoreWeights(shape = 0f, prior = 0f),
            ScoreWeights(shape = 1f, prior = 0.3f),
            ScoreWeights(shape = 2f, prior = 1.2f),
        )
        val rows = SwipeHarness.weightSweep(records, indexOf("hey"), grid, PruneTuning())
        assertEquals(grid, rows.map { it.weights })
    }

    /**
     * The sweep's rows have to be comparable with every other figure in the report, so a row at
     * the defaults must be the plain run — this is what catches a sweep that quietly built its
     * decoder with different tuning or a different sample count.
     *
     * Review: a one-word index made this unfalsifiable, because top-1 and top-3 were both pinned
     * at `1f` whatever the decoder did. The decoy index is the one from
     * [theReportSeparatesTopOneFromTopThree], where `hy` and `hey` trace the identical line and
     * only the prior separates them, so the two counters read `0f` and `1f` and a decoder built
     * differently enough to break the tie the other way shows up.
     */
    @Test fun aSweepAtTheDefaultsAgreesWithAPlainRun() {
        val index = WordIndex(listOf(IndexedWord("hy", 0.9f), IndexedWord("hey", 0.4f)))
        val plain = SwipeHarness.run(records, SwipeDecoder(index), index)
        val row = SwipeHarness.weightSweep(records, index, listOf(ScoreWeights()), PruneTuning()).single()
        assertEquals(0f, plain.top1, "the decoy must win top-1, or this test is saturated again")
        assertEquals(1f, plain.top3)
        assertEquals(plain.top1, row.top1)
        assertEquals(plain.top3, row.top3)
    }

    /** An empty grid sweeps nothing, so the caller prints no rows. A header with no rows under it
     *  would otherwise read as "the sweep found nothing" rather than "the sweep did not run". */
    @Test fun anEmptyGridSweepsNothing() {
        assertEquals(
            emptyList(),
            SwipeHarness.weightSweep(records, indexOf("hey"), emptyList(), PruneTuning()),
        )
    }

    /**
     * All-zero weights offer nothing, so a grid point at zero reports a clean 0 rather than
     * something arbitrary.
     *
     * Review: this pins only the empty strip, which is all the harness can see — the decoder
     * filters on `!isNaN() && score >= floor` and rejects `NaN` and `0f` alike. That the score is
     * `0f` and not `NaN` is pinned where it is decided, by
     * `SwipeScorerTest.allZeroWeightsScoreZeroRatherThanNaN`.
     */
    @Test fun allZeroWeightsOfferNothing() {
        val rows = SwipeHarness.weightSweep(
            records, indexOf("hey"),
            listOf(ScoreWeights(location = 0f, shape = 0f, prior = 0f)),
            PruneTuning(minimumScore = 0.01f),
        )
        assertEquals(0f, rows.single().top3)
    }

    /**
     * One definition of "usable", so that two measurements discard the same warm-up.
     *
     * The real-index sweep filtered the records and then dropped 150; `SwipeIndexOnDeviceTest`
     * dropped 150 and then let the harness filter. With any inactive or unlabelled record in the
     * file the two discard different gestures and measure different sets, while both report the
     * same "150 warm-up, 850 measured" header -- a disagreement that would read as a model
     * difference. The 1 000 records in use today are all labelled, so nothing showed; this fixture
     * is what such a file looks like.
     */
    @Test fun theWarmUpSplitIsTakenFromTheRecordsAHarnessWouldActuallyScore() {
        val template = records.first { it.activeMode && !it.targetWord.isNullOrEmpty() }
        val mixed = listOf(
            template.copy(targetWord = null),
            template.copy(activeMode = false),
            template.copy(targetWord = "first"),
            template.copy(targetWord = "second"),
        )

        val filteredThenDropped = SwipeHarness.usable(mixed).drop(2)
        val droppedThenFiltered = SwipeHarness.usable(mixed.drop(2))

        assertEquals(emptyList(), filteredThenDropped.map { it.targetWord })
        assertEquals(listOf("first", "second"), droppedThenFiltered.map { it.targetWord })
    }
}
