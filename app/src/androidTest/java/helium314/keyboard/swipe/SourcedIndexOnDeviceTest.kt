// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import helium314.keyboard.swipe.harness.RealIndexFixture
import helium314.keyboard.swipe.harness.SwipeHarness
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The index with frequencies and languages, built from the real dictionaries on this device.
 *
 * Leaves the uncut index where `tools/run-device-tests.sh` collects it, for the formula comparison
 * on the PC, and measures here what only a phone can say: load time, memory and decode time.
 */
@RunWith(AndroidJUnit4::class)
class SourcedIndexOnDeviceTest {

    @Test fun buildTheIndexWithFrequencies() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "swipe")
        val dicts = dir.listFiles { f: File -> f.isFile && f.name.endsWith(".dict") }
            ?.sortedBy { it.name }.orEmpty()
        assertTrue(dicts.isNotEmpty(), "no .dict in ${dir.absolutePath}")
        val outside = File(assertNotNull(context.getExternalFilesDir(null)), "swipe")
        assertTrue(outside.isDirectory || outside.mkdirs(), "could not create ${outside.absolutePath}")

        val report = StringBuilder()
        val sources = dicts.map { dict ->
            IndexBuilder.sourceFrom(dict).also {
                report.appendLine("${dict.name}: ${it.words.size} words, language ${it.language}")
            }
        }
        val uncut = File(outside, "sourced-index.bin")
        SourcedIndex.of(sources, FORMULA, Int.MAX_VALUE).write(uncut, RealIndexFixture.SOURCED_FINGERPRINT)
        assertNotNull(SourcedIndex.read(uncut, RealIndexFixture.SOURCED_FINGERPRINT))

        val shipped = File(context.cacheDir, "sourced-shipped.bin")
        SourcedIndex.of(sources, FORMULA, IndexBuilder.DEFAULT_CAP).write(shipped, "shipped")
        val empty = settledHeapBytes()
        val started = System.nanoTime()
        val index = assertNotNull(SourcedIndex.read(shipped, "shipped")).index(FORMULA)
        report.appendLine("load: ${(System.nanoTime() - started) / 1_000_000} ms, file ${shipped.length() / 1024} KB")
        report.appendLine("retained: %.1f MB for ${index.words.size} words".format((settledHeapBytes() - empty) / (1024.0 * 1024.0)))
        shipped.delete()

        val records = SwipeHarness.usable(
            File(dir, "gestures.json").inputStream().buffered().use { SwipeHarness.parse(it) })
        val decoder = SwipeDecoder(index)
        SwipeHarness.run(records.take(RealIndexFixture.WARMUP), decoder, index)
        report.append(SwipeHarness.run(records.drop(RealIndexFixture.WARMUP), decoder, index))
        report.appendLine()
        report.appendLine("with the decoder: %.1f MB".format((settledHeapBytes() - empty) / (1024.0 * 1024.0)))
        assertTrue(index.words.isNotEmpty() && records.isNotEmpty())
        File(outside, "sourced-index-report.txt").writeText(report.toString())
    }

    private fun settledHeapBytes(): Long {
        val runtime = Runtime.getRuntime()
        repeat(3) {
            runtime.gc()
            System.runFinalization()
            Thread.sleep(120)
        }
        return runtime.totalMemory() - runtime.freeMemory()
    }

    private companion object {
        val FORMULA = WordPrior.LOG_RANK
    }
}
