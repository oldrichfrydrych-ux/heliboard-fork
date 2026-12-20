// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.PruneTuning
import helium314.keyboard.swipe.SwipeDecoder
import helium314.keyboard.swipe.WordIndex
import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The scoring weights and the vocabulary cap, swept against an index built from real dictionaries.
 *
 * The shipped weights were tuned on 2026-12-08 against an index built from the recordings' **own**
 * vocabulary, which carries the answer in its prior. The same gestures score top-3 0.8235 against
 * that index and 0.6376 against a real one, so nineteen points of the tuning's apparent quality
 * came from the answer key. This is the re-run `ScoreWeights`' own documentation asks for.
 *
 * Off unless `SWIPE_REAL_INDEX` and `SWIPE_REAL_GESTURES` name the two files a device run leaves
 * behind, so `./gradlew test` is unaffected and no recording enters this repository.
 *
 * The two guards below are the point of the first half of this file. A fixture a sweep cannot read
 * must stop it, never silently shrink it: the on-device suite spent two runs reporting `OK` in
 * 0.05 s because its fixtures were in another directory and its guard was a bare `return`.
 */
class RealIndexWeightSweepTest {

    @Test fun loadRealIndexRejectsAFileTheFingerprintDoesNotMatch() {
        val file = File.createTempFile("not-an-index", ".bin").also { it.writeText("junk") }
        val thrown = assertFailsWith<IllegalStateException> { loadRealIndex(file) }
        assertTrue(
            thrown.message!!.contains(file.name),
            "the message must name the file it could not read, was: ${thrown.message}",
        )
    }

    @Test fun usableRecordsRejectsASetWithNothingLabelled() {
        val unlabelled = SwipeHarness
            .parse(File("src/test/resources/swipe/fixture.json").readText())
            .filter { it.targetWord.isNullOrEmpty() }
        assertTrue(unlabelled.isNotEmpty(), "the fixture is supposed to carry an unlabelled record")
        assertFailsWith<IllegalStateException> { usableRecords(unlabelled) }
    }

    @Test fun sweepWeightsAndCapsAgainstTheRealIndex() {
        val indexFile = realIndexFile() ?: return
        val gesturesFile = realGesturesFile() ?: return

        val index = loadRealIndex(indexFile)
        val records = usableRecords(
            gesturesFile.inputStream().buffered().use { SwipeHarness.parse(it) }
        )
        val warmUp = records.take(RealIndexFixture.WARMUP)
        val measured = records.drop(RealIndexFixture.WARMUP)
        check(measured.isNotEmpty()) {
            "all ${records.size} records would be spent on the warm-up of ${RealIndexFixture.WARMUP}"
        }

        val report = StringBuilder()
        report.appendLine("# Scoring weights and cap, against an index built from real dictionaries")
        report.appendLine("index:    ${indexFile.name} ${indexFile.length()} bytes")
        report.appendLine("          sha256 ${sha256(indexFile)}")
        report.appendLine("          ${index.words.size} words, fingerprint ${RealIndexFixture.FINGERPRINT}")
        report.appendLine("gestures: ${gesturesFile.name} ${gesturesFile.length()} bytes")
        report.appendLine("          sha256 ${sha256(gesturesFile)}")
        report.appendLine("          ${records.size} labelled, ${RealIndexFixture.WARMUP} discarded as warm-up, ${measured.size} measured")
        report.appendLine()
        report.appendLine("Columns @0 are at no score floor -- how high this combiner can reach.")
        report.appendLine("Columns @.5 are at the shipped minimumScore -- what a phone would do.")

        for (cap in RealIndexFixture.CAPS) {
            if (cap > index.words.size) continue
            val capped = WordIndex(index.words.take(cap))
            // Discarded: the first few hundred decodes of a cap pay for JIT, exactly as the first
            // few hundred on the phone pay for a cold cache. The device run discards the same set.
            SwipeHarness.run(warmUp, SwipeDecoder(capped), capped)

            val free = SwipeHarness.weightSweep(
                measured, capped, WeightGrid.POINTS, PruneTuning(minimumScore = 0f))
            val shipped = SwipeHarness.weightSweep(
                measured, capped, WeightGrid.POINTS, PruneTuning())

            report.appendLine()
            report.appendLine("## cap $cap (effective ${capped.words.size} words)")
            report.appendLine("  shape  prior  top1@0  top3@0  top1@.5 top3@.5  decode us(med/p95)")
            for ((noFloor, withFloor) in free.zip(shipped)) {
                report.appendLine("  %5.2f  %5.2f  %.4f  %.4f   %.4f  %.4f  %6d/%-6d".format(
                    noFloor.weights.shape, noFloor.weights.prior,
                    noFloor.top1, noFloor.top3, withFloor.top1, withFloor.top3,
                    withFloor.medianMicros, withFloor.p95Micros,
                ))
            }
        }

        val out = System.getenv("SWIPE_REPORT")?.takeIf { it.isNotBlank() }?.let(::File)
            ?: File(indexFile.parentFile ?: indexFile, "real-index-sweep.txt")
        out.writeText(report.toString())
        assertTrue(out.length() > 0, "the sweep wrote no report to $out")
    }

    /** Named in the report because this is the second time a swipe figure has turned out to be
     *  unreproducible, the first for want of knowing which files produced it. */
    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { stream ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
