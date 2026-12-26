// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import androidx.test.platform.app.InstrumentationRegistry
import helium314.keyboard.swipe.harness.RealIndexFixture
import helium314.keyboard.swipe.harness.SwipeHarness
import org.junit.Test
import java.io.File
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The index with frequencies and languages, built from the real dictionaries on this device.
 *
 * Leaves the uncut index where `tools/run-device-tests.sh` collects it, for the formula comparison
 * on the PC, and measures here what only a phone can say: load time, memory and decode time.
 */
class SourcedIndexOnDeviceTest {

    @Test fun buildTheIndexWithFrequencies() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // The dictionaries themselves, not copies: the copies earlier measurements used lived in
        // files/swipe and are gone. English comes from the APK because an install with a new
        // versionCode deletes the extracted one until the keyboard next runs.
        val czech = File(context.filesDir, "dicts/cs/main_user.dict")
        assertTrue(czech.isFile, "no Czech dictionary at ${czech.absolutePath}")
        val english = File(context.cacheDir, "measured-en-US.dict")
        context.assets.open("dicts/main_en-US.dict").use { from ->
            english.outputStream().use { from.copyTo(it) }
        }
        val dicts = listOf(czech, english)
        val outside = File(assertNotNull(context.getExternalFilesDir(null)), "swipe")
        assertTrue(outside.isDirectory || outside.mkdirs(), "could not create ${outside.absolutePath}")

        val report = StringBuilder()
        val sources = dicts.map { dict ->
            IndexBuilder.fromDictionaryFile(dict).also {
                report.appendLine("${dict.name}: ${it.words.size} words, language ${it.language}")
            }
        }
        english.delete()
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
            File(outside, "gestures.json").inputStream().buffered().use { SwipeHarness.parse(it) })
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
        val FORMULA = WordPrior.SHIPPED
    }
}
