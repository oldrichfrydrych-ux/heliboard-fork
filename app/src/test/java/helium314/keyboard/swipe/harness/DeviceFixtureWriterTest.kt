// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.SourceWords
import helium314.keyboard.swipe.SourcedIndex
import helium314.keyboard.swipe.SwipeDecoder
import helium314.keyboard.swipe.WordPrior
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Writes the fixture the on-device measurement replays.
 *
 * The phone cannot do what this does. A batch is tens of megabytes of JSON whose parsed form would
 * not fit an app heap, and the index has to come from the *whole* batch's vocabulary or the decode
 * is easier than the real thing — so the index is built here, at full size, and serialised, while
 * only a slice of gestures goes across. What the device then replays is the real index against real
 * strokes, with the heap cost paid on this side.
 *
 * Off unless `SWIPE_DEVICE_OUT` names an output directory, like the replay itself.
 */
class DeviceFixtureWriterTest {

    @Test fun writeTheFixtureForTheDevice() {
        val out = System.getenv("SWIPE_DEVICE_OUT")?.takeIf { it.isNotBlank() }?.let(::File) ?: return
        val dataDir = recordedDataDir() ?: return
        val batches = batchesIn(dataDir)
        assertTrue(batches.isNotEmpty(), "no *.json.zst in $dataDir")
        out.mkdirs()

        val records = batches.flatMap { parseZstBatch(it) }
        // Every word at one frequency, which is one prior for all of them.
        val words = SwipeHarness.indexFrom(records, uniformPrior = true).words.map { it.word to 100 }
        val index = SourcedIndex.of(listOf(SourceWords("recorded", words)), WordPrior.SHIPPED, words.size)
        index.write(File(out, "index.bin"), FINGERPRINT)

        // The slice the device replays. Suggestions are dropped: on the device the index comes from
        // the file, so they are only weight -- about half the bytes.
        // Grouped by layout, because a device has exactly one for a whole session and a recorded
        // set has one per contributor. Interleaving them is the one thing a phone never does, and
        // it is what anything the decoder caches per layout gets judged against.
        val slice = records
            .filter { it.activeMode && !it.targetWord.isNullOrEmpty() }
            .take(SLICE)
            .sortedBy { it.keyboardInfo.hashCode() }
            .map { it.copy(suggestions = emptyList()) }
        File(out, "gestures.json").writeText(SwipeHarness.encode(slice))

        File(out, "fixture.txt").writeText(
            "batches: ${batches.joinToString { it.name }}\n" +
                "records read: ${records.size}\n" +
                "index words: ${index.words.size}\n" +
                "gestures in slice: ${slice.size}\n"
        )
        assertTrue(File(out, "index.bin").length() > 0)
        assertTrue(slice.isNotEmpty())

        // The desktop half of the comparison, run here rather than read off an earlier report: the
        // phone factor only means anything if both sides replayed the same strokes against the same
        // index with the same warm-up. Same harness, same code, one machine apart.
        val reread = SourcedIndex.read(File(out, "index.bin"), FINGERPRINT)?.index(WordPrior.SHIPPED)
        assertTrue(reread != null, "the index we just wrote did not read back")
        val decoder = SwipeDecoder(reread!!)
        SwipeHarness.run(slice.take(WARMUP), decoder, reread)
        val measured = slice.drop(WARMUP)
        File(out, "jvm-report.txt").writeText(
            buildString {
                appendLine("# Desktop JVM, same fixture as the device")
                appendLine("jvm: ${System.getProperty("java.vm.name")} ${System.getProperty("java.version")}")
                appendLine("warm-up gestures discarded: $WARMUP")
                appendLine()
                append(SwipeHarness.run(measured, decoder, reread))
                appendLine()
                append(SwipeHarness.prune(measured, decoder, reread))
            }
        )
    }

    companion object {
        /** Enough gestures for a p95 to mean something, few enough to parse in an app heap. */
        const val SLICE = 1000

        /** The index here is built from a recording, not from a dictionary, so the fingerprint says
         *  that rather than naming dictionaries it never read. */
        const val FINGERPRINT = "recorded-batch-replay"

        /** Must match the on-device test's warm-up, or the two medians are not comparable. */
        const val WARMUP = 150
    }
}
