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
        val dir = dataDir() ?: return
        val batches = dir.listFiles { f: File -> f.name.endsWith(".json.zst") }
            ?.sortedBy { it.name }
            .orEmpty()
        assertTrue(batches.isNotEmpty(), "no *.json.zst in $dir")

        val report = StringBuilder()
        report.appendLine("# Recorded-batch replay — development signal, NOT the baseline")
        report.appendLine("# index = the batch's own targets + recorded suggestions, per file")
        for (batch in batches) {
            val records = SwipeHarness.parseZst(batch)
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
        }

        val out = System.getenv("SWIPE_REPORT")?.let(::File)
            ?: File(dir.parentFile ?: dir, "replay-report.txt")
        out.writeText(report.toString())
        assertTrue(out.length() > 0)
    }

    /**
     * Where the batches are, or null to skip.
     *
     * `SWIPE_DATA_DIR` is the documented way, but a Gradle test JVM inherits its environment from
     * whichever daemon happens to be alive, so a variable exported for one invocation may never
     * reach it. [POINTER] is the reliable way: a git-ignored one-line file holding the path. Tests
     * run with `app/` as their working directory, hence the `../`.
     */
    private fun dataDir(): File? {
        System.getenv("SWIPE_DATA_DIR")?.takeIf { it.isNotBlank() }?.let { return File(it) }
        val pointer = File(POINTER)
        if (!pointer.isFile) return null
        return pointer.readLines().firstOrNull { it.isNotBlank() }?.trim()?.let(::File)
    }

    private companion object {
        const val POINTER = "../.superpowers/swipe-data-dir.txt"

        /** Key centres on a row sit one key width apart, so the interesting range is below 1.0:
         *  at and above it the gate reaches the next key along and stops discriminating. The last
         *  value is effectively the gate switched off, for comparison. */
        val RADII = listOf(0.6f, 0.75f, 0.9f, 1.2f, 99f)

        /** How many missed letters to forgive. 0 was measured first and rejected a third of the
         *  correct answers; the question is whether it is one badly cut corner per word. */
        val MISSES = listOf(0, 1, 2)
    }
}
