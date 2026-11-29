// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.PruneTuning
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
    }
}
