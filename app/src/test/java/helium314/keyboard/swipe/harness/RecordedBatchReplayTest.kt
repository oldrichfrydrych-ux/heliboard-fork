// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.PruneTuning
import helium314.keyboard.swipe.ScoreWeights
import helium314.keyboard.swipe.SwipeDecoder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Replays whole recorded batches through the decoder, when a directory of them is given.
 *
 * **Off by default and committed empty-handed.** It runs only when `SWIPE_DATA_DIR` names a
 * directory of `*.gestures.json.zst` files, so a plain `./gradlew test` is unaffected and no
 * licensed recording ever enters this repository. The report lands in a file rather than the test
 * log because the numbers are the point of the run.
 *
 * What it produces is **a development signal, not the baseline.** The plan's Task 6 baseline is
 * Olda's own recorded swipes on his own phone with the real dictionary index. A third-party batch
 * differs in three ways that all push the number around: the strokes are other people's thumbs,
 * the set is biased toward gestures some other decoder accepted, and the index here is the
 * batch's own vocabulary rather than 150 000 words from a `.dict`. Useful for catching recall bugs
 * and moving the tuning constants; not a quality claim.
 */
class RecordedBatchReplayTest {

    @Test fun replayEveryBatchInTheGivenDirectory() {
        val dir = recordedDataDir() ?: return
        val batches = batchesIn(dir)
        assertTrue(batches.isNotEmpty(), "no *.json.zst in $dir")

        val report = StringBuilder()
        report.appendLine("# Recorded-batch replay — development signal, NOT the baseline")
        report.appendLine("# index = the batch's own targets + recorded suggestions, per file")
        for (batch in batches) {
            val records = parseZstBatch(batch)
            report.appendLine()
            report.appendLine("## ${batch.name}  (${records.size} records)")
            report.appendLine("active+labelled: " +
                records.count { it.activeMode && !it.targetWord.isNullOrEmpty() })
            for (uniform in listOf(true, false)) {
                val index = SwipeHarness.indexFrom(records, uniformPrior = uniform)
                val result = SwipeHarness.run(records, SwipeDecoder(index), index)
                report.appendLine(if (uniform) "prior: uniform" else "prior: batch frequency")
                report.append(result.toString().prependIndent("  "))
            }
            // Pruning is prior-independent -- the gates never look at one -- so once per batch.
            val index = SwipeHarness.indexFrom(records, uniformPrior = true)
            report.appendLine("pruning")
            report.append(SwipeHarness.prune(records, SwipeDecoder(index), index)
                .toString().prependIndent("  "))

            // The traversal radius sweep. A gate's unforgivable error is rejecting a word that was
            // really swiped, so recall and survivors are read together: the radius to pick is the
            // smallest one that has not started costing top-3. The uniform prior is used
            // throughout, since it is the figure that measures shape and location alone.
            report.appendLine("traversal gate sweep (uniform prior)")
            report.appendLine("  radius miss   top1    top3   scored(med/p95)  decode us(med/p95)")
            for (radius in RADII) for (misses in MISSES) {
                val tuning = PruneTuning(traversedKeyRadius = radius, traversedMisses = misses)
                val decoder = SwipeDecoder(index, tuning = tuning)
                val recall = SwipeHarness.run(records, decoder, index)
                val pruning = SwipeHarness.prune(records, decoder, index)
                report.appendLine("  %6.2f %4d  %.4f  %.4f  %7d/%-7d  %6d/%-6d".format(
                    radius, misses, recall.top1, recall.top3,
                    pruning.survivorsMedian, pruning.survivorsP95,
                    recall.medianMicros, recall.p95Micros,
                ))
            }

            // The minimum score. Without one the decoder never declines: nothing downstream can
            // suppress a swipe candidate, so a scribble inserts whatever word its two ends happen
            // to sit near. The cost is recall, and this is what it costs.
            report.appendLine("minimum score sweep (uniform prior)")
            report.appendLine("  floor    top1    top3   offered/gesture")
            for (floor in FLOORS) {
                val decoder = SwipeDecoder(index, tuning = PruneTuning(minimumScore = floor))
                val recall = SwipeHarness.run(records, decoder, index)
                val offered = SwipeHarness.offeredPerGesture(records, decoder)
                report.appendLine("  %5.2f  %.4f  %.4f  %.2f".format(
                    floor, recall.top1, recall.top3, offered,
                ))
            }

            // How finely the path is sampled. Both channels and the ideal-path fill are linear in
            // it, and it is the only dial that cuts the gates and the scorer at once -- 64 was a
            // starting value. Recall is what it is traded against: too coarse and two words'
            // strokes stop being distinguishable.
            report.appendLine("sample count sweep (uniform prior)")
            report.appendLine("  samples   top1    top3   gates us(med/p95)  decode us(med/p95)")
            for (samples in SAMPLE_COUNTS) {
                val decoder = SwipeDecoder(index, sampleCount = samples)
                val recall = SwipeHarness.run(records, decoder, index)
                val pruning = SwipeHarness.prune(records, decoder, index)
                report.appendLine("  %7d  %.4f  %.4f  %6d/%-6d     %6d/%-6d".format(
                    samples, recall.top1, recall.top3,
                    pruning.medianMicros, pruning.p95Micros,
                    recall.medianMicros, recall.p95Micros,
                ))
            }

            // The scoring weights, and the only dials here that have never been swept: every
            // sweep above this one was latency work. Two differences from them, both deliberate.
            // The index carries the batch's frequency prior rather than a uniform one, because
            // the prior's weight is one of the dials and under a uniform prior that channel
            // carries no information at all -- a uniform-prior weight sweep would measure
            // nothing. And every point is run twice: a score is a weighted mean including the
            // word's prior, and most words carry a low one, so a prior-heavy weighting drags the
            // winning score down to `minimumScore` and the floor rejects the candidates that
            // weighting just promoted. At no floor the columns say how high this combiner can
            // reach; at the shipped 0.5 they say what a phone would do. Read both.
            val priorIndex = SwipeHarness.indexFrom(records, uniformPrior = false)
            val usable = records.count { it.activeMode && !it.targetWord.isNullOrEmpty() }
            val free = SwipeHarness.weightSweep(
                records, priorIndex, WEIGHT_GRID, PruneTuning(minimumScore = 0f))
            val shipped = SwipeHarness.weightSweep(
                records, priorIndex, WEIGHT_GRID, PruneTuning())
            report.appendLine("weight sweep (batch frequency prior, " +
                "${WEIGHT_GRID.size} points, $usable gestures)")
            report.appendLine("  shape  prior  top1@0  top3@0  top1@.5 top3@.5  decode us(med/p95)")
            for ((noFloor, withFloor) in free.zip(shipped)) {
                report.appendLine("  %5.2f  %5.2f  %.4f  %.4f   %.4f  %.4f  %6d/%-6d".format(
                    noFloor.weights.shape, noFloor.weights.prior,
                    noFloor.top1, noFloor.top3, withFloor.top1, withFloor.top3,
                    withFloor.medianMicros, withFloor.p95Micros,
                ))
            }
        }

        val out = System.getenv("SWIPE_REPORT")?.let(::File)
            ?: File(dir.parentFile ?: dir, "replay-report.txt")
        out.writeText(report.toString())
        assertTrue(out.length() > 0)
    }

    private companion object {
        /** Key centres on a row sit one key width apart, so the interesting range is below 1.0:
         *  at and above it the gate reaches the next key along and stops discriminating. The last
         *  value is effectively the gate switched off, for comparison. */
        val RADII = listOf(0.6f, 0.75f, 0.9f, 1.2f, 99f)

        /** How many missed letters to forgive. 0 was measured first and rejected a third of the
         *  correct answers; the question is whether it is one badly cut corner per word. */
        val MISSES = listOf(0, 1, 2)

        /** Powers of two around the unmeasured 64, plus a deliberately absurd floor: a handful of
         *  points cannot tell two words' strokes apart, and the sweep should show that. */
        val SAMPLE_COUNTS = listOf(8, 12, 16, 24, 32, 48, 64, 96)

        /** Scores are `0f..1f`; a perfect trace of a short word scores about 0.92 and an obviously
         *  wrong word about 0.42, so the interesting range is between. */
        val FLOORS = listOf(0f, 0.3f, 0.4f, 0.45f, 0.5f, 0.55f, 0.6f, 0.7f)

        /** Read relative to `location`, which is held at 1f: the combiner divides by the weights'
         *  sum, so scaling all three leaves every score identical and there are only two degrees
         *  of freedom. 0f asks whether the channel earns its place at all; 2f asks what happens
         *  when it outweighs the other two together. */
        val SHAPE_WEIGHTS = listOf(0f, 0.25f, 0.5f, 1f, 2f)

        /** `0.3f` is the never-questioned starting value and sits in the middle. Switching the
         *  prior on at that weight is worth 29 points of top-1 against 10 of top-3 — so the
         *  channel that decides *which* plausible word wins is the one weighted lowest, and the
         *  range runs up to where it dominates both others and down to off. Non-negative
         *  throughout: a negative weight would put scores outside the `0f..1f` the engine assumes
         *  everywhere, and `minimumScore` compares against. */
        val PRIOR_WEIGHTS = listOf(0f, 0.15f, 0.3f, 0.6f, 1.2f, 2.4f)

        /** Thirty points over two dials. */
        val WEIGHT_GRID = SHAPE_WEIGHTS.flatMap { shape ->
            PRIOR_WEIGHTS.map { prior -> ScoreWeights(location = 1f, shape = shape, prior = prior) }
        }
    }
}
