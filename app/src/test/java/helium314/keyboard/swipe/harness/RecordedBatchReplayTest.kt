// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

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
    }
}
