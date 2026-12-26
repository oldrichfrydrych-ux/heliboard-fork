// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import helium314.keyboard.swipe.harness.RealIndexFixture
import helium314.keyboard.swipe.harness.SwipeHarness
import org.junit.Test
import java.io.File
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The measurement the whole decoder plan was deferred for.
 *
 * Everything until now used an index built from a *recording's* vocabulary with a faked language
 * prior, because a `.dict` cannot be opened on the JVM. This builds the real thing on the phone,
 * from a real dictionary, at the real cap — and then replays the recorded gestures against it, so
 * the recall figure finally uses the prior the shipped engine will have.
 *
 * It also measures the one cost nothing has measured yet: **how long building the index takes**,
 * which is what a cold start pays the first time, and what the persisted cache exists to avoid.
 *
 * Off unless a `.dict` has been pushed to the app's own files directory. Never run this through
 * `connectedAndroidTest` — that task uninstalls the app under test and takes its data with it.
 */
class SwipeIndexOnDeviceTest {

    @Test fun measureARealIndexOnThisDevice() {
        val dir = File(
            InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "swipe"
        )
        val dicts = dir.listFiles { f: File -> f.isFile && f.name.endsWith(".dict") }
            ?.sortedBy { it.name }
            .orEmpty()
        assertTrue(
            dicts.isNotEmpty(),
            "no .dict in ${dir.absolutePath}: this run would measure nothing and report OK. " +
                "See docs/superpowers/notes/2026-12-20-on-device-suite-real-fixtures.md for how " +
                "to put the fixtures back.",
        )

        val report = StringBuilder()
        report.appendLine("# Real index, built on this device")
        report.appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
        report.appendLine("android: ${Build.VERSION.RELEASE} (sdk ${Build.VERSION.SDK_INT})")
        report.appendLine("cap: ${CAPS.max()} (shipped default: ${IndexBuilder.DEFAULT_CAP})")
        report.appendLine()

        // Reuse an index this test already built. Walking a dictionary takes minutes on a phone,
        // and a cap sweep must not pay that once per cap.
        val serialised = File(dir, "real-index.bin")
        val emptyHeap = settledHeapBytes()
        val cached = SourcedIndex.read(serialised, FINGERPRINT)?.index(WordPrior.SHIPPED)
        if (cached != null) {
            report.appendLine("reusing the index built earlier: ${cached.words.size} words")
            report.appendLine("serialised: ${serialised.length() / 1024} KB")
            report.appendLine(
                "retained in RAM: %.1f MB, settled".format(
                    (settledHeapBytes() - emptyHeap) / (1024.0 * 1024.0)
                )
            )
            replay(dir, cached, report)
            publish(dir, serialised, report)
            return
        }

        val sources = ArrayList<SourceWords>(dicts.size)
        for (dict in dicts) {
            val before = settledHeapBytes()
            val started = System.nanoTime()
            val words = IndexBuilder.fromDictionaryFile(dict, CAPS.max())
            val millis = (System.nanoTime() - started) / 1_000_000
            val used = (settledHeapBytes() - before) / (1024 * 1024)
            sources.add(words)
            report.appendLine("${dict.name}: ${dict.length() / (1024 * 1024)} MB of dictionary")
            report.appendLine("  words indexed: ${words.words.size}")
            report.appendLine("  build time: ${millis} ms")
            report.appendLine("  heap grew by: ~$used MB, settled")
        }

        val index = SourcedIndex.of(sources, WordPrior.SHIPPED, CAPS.max())
        index.write(serialised, FINGERPRINT)
        report.appendLine()
        report.appendLine("merged index: ${index.words.size} words")
        report.appendLine("serialised: ${serialised.length() / 1024} KB (spec allows < 30 MB)")

        // Reading it back is what a warm start does, and it is the cost the cache buys.
        val readStarted = System.nanoTime()
        val reread = SourcedIndex.read(serialised, FINGERPRINT)?.index(WordPrior.SHIPPED)
        report.appendLine("read back: ${(System.nanoTime() - readStarted) / 1_000_000} ms")
        assertNotNull(reread, "the index we just wrote did not read back")

        replay(dir, reread, report)
        publish(dir, serialised, report)
        assertTrue(index.words.isNotEmpty(), "the dictionary produced no indexable words")
    }

    /**
     * The recorded gestures against a real index with a real prior, at several caps.
     *
     * The cap is swept by **truncating** the index rather than rebuilding it: `SourcedIndex.of`
     * leaves it sorted by prior, so the first N words are exactly the N most probable — which is
     * what a smaller cap would have kept. Rebuilding per cap would cost minutes each.
     */
    private fun replay(dir: File, index: WordIndex, report: StringBuilder) {
        val gestures = File(dir, "gestures.json")
        assertTrue(
            gestures.isFile,
            "no gestures.json in ${dir.absolutePath}: the index was built but nothing replayed it.",
        )
        // Filtered before the split, not after: SwipeHarness.usable is the one definition both
        // this measurement and the JVM weight sweep take their warm-up from.
        val records = SwipeHarness.usable(
            gestures.inputStream().buffered().use { SwipeHarness.parse(it) }
        )
        assertTrue(
            records.size > WARMUP,
            "only ${records.size} of the records are labelled and active; $WARMUP are warm-up",
        )

        report.appendLine()
        report.appendLine("## Recorded gestures, real index, real prior. Warm-up discarded: $WARMUP")
        report.appendLine("    cap    top1    top3   scored(med/p95)  decode us(med/p95/max)")
        for (cap in CAPS) {
            if (cap > index.words.size) continue
            val capped = WordIndex(index.words.take(cap))
            val decoder = SwipeDecoder(capped)
            SwipeHarness.run(records.take(WARMUP), decoder, capped)
            val measured = records.drop(WARMUP)
            val recall = SwipeHarness.run(measured, decoder, capped)
            val pruning = SwipeHarness.prune(measured, decoder, capped)
            report.appendLine(
                "%7d  %.4f  %.4f  %7d/%-7d  %6d/%6d/%-7d".format(
                    cap, recall.top1, recall.top3,
                    pruning.survivorsMedian, pruning.survivorsP95,
                    recall.medianMicros, recall.p95Micros, recall.maxMicros,
                )
            )
        }
    }

    /**
     * The report and the index, left where `tools/run-device-tests.sh` can collect them.
     *
     * Both are written to the app's internal files directory, which that script cannot read and
     * which only a `debug` install opens through `run-as`. The JVM weight sweep needs the index
     * file itself, so a copy goes to the external files directory the script already pulls.
     * Copying rather than moving: the internal one is what the next run reuses instead of walking
     * the dictionaries again.
     */
    /**
     * Used heap after asking the collector to settle, so a difference across one allocation means
     * what it says.
     *
     * The old per-dictionary line subtracted two raw `totalMemory() - freeMemory()` readings and
     * printed "heap grew by: ~-105 MB", which is what that subtraction gives when the collector
     * runs in between -- a number with the wrong sign and no meaning. Three collections with a
     * pause between them is not exact either, but it is repeatable, and the spec's budget is "< 30
     * MB added by the engine", which is a figure this can actually be compared against.
     *
     * It measures the index. The decoder's letter buckets are built lazily on first decode and are
     * not in this number.
     */
    private fun settledHeapBytes(): Long {
        val runtime = Runtime.getRuntime()
        repeat(3) {
            runtime.gc()
            System.runFinalization()
            Thread.sleep(120)
        }
        return runtime.totalMemory() - runtime.freeMemory()
    }

    private fun publish(dir: File, serialised: File, report: StringBuilder) {
        File(dir, "index-report.txt").writeText(report.toString())
        val external = InstrumentationRegistry.getInstrumentation().targetContext
            .getExternalFilesDir(null)
        assertNotNull(external, "no external files dir: the report cannot be collected off the phone")
        val outside = File(external, "swipe")
        assertTrue(
            outside.isDirectory || outside.mkdirs(),
            "could not create ${outside.absolutePath}: the report cannot be collected off the phone",
        )
        File(outside, "index-report.txt").writeText(report.toString())
        if (serialised.isFile) serialised.copyTo(File(outside, serialised.name), overwrite = true)
    }

    private companion object {
        val FINGERPRINT = RealIndexFixture.FINGERPRINT

        /** Matches the decode measurement's warm-up, so the two are comparable. */
        val WARMUP = RealIndexFixture.WARMUP

        /** The cap list lives in RealIndexFixture, where the JVM sweep reads the same one. */
        val CAPS = RealIndexFixture.CAPS
    }
}
