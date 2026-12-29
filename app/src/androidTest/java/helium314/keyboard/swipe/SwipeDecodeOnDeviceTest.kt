// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import helium314.keyboard.swipe.harness.SwipeHarness
import org.junit.Test
import java.io.File
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * How long a decode really takes on this phone.
 *
 * **This is the measurement the replay could not make.** Every latency number so far came from a
 * desktop JVM and was carried to the phone by a guessed 3-6x factor, which was the widest remaining
 * uncertainty in the whole decoder: it decided whether the p95 fitted the spec's 50 ms budget or
 * missed it by double. ART is a different compiler on a different memory system, and the answer was
 * never going to come out of another projection.
 *
 * It replays the *same* harness over the *same* recorded strokes against the *same* full-size index,
 * so the only thing that changed is the machine. The index arrives serialised because building it
 * needs the whole batch parsed at once, which does not fit an app heap — see
 * `DeviceFixtureWriterTest`, which writes what this reads.
 *
 * **Fails when the fixture has not been pushed, rather than passing quietly.** It used to return
 * early, which is how two runs reported `OK (3 tests)` in 0.05 s while measuring nothing --
 * `2026-12-20-on-device-suite-real-fixtures.md` was written about exactly that, and
 * `SwipeIndexOnDeviceTest` beside it has asserted ever since. A bare device is meant to go red
 * here: a measurement that cannot run has not passed.
 *
 * **Never run this with `./gradlew connectedDebugNoMinifyAndroidTest`.** That task uninstalls the
 * app under test when it finishes, which on this project is the keyboard someone is actually using:
 * it takes the whole data directory with it — settings, snippets, in-app dictionaries — and the
 * fixture and report along with them. It did exactly that once. Install by hand and drive the
 * instrumentation directly instead; `docs/superpowers/notes/2026-11-29-swipe-replay-signal.md` has
 * the commands.
 */
class SwipeDecodeOnDeviceTest {

    @Test fun measureDecodeLatencyOnThisDevice() {
        val dir = File(
            InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "swipe"
        )
        val indexFile = File(dir, "index.bin")
        val gesturesFile = File(dir, "gestures.json")
        assertTrue(
            indexFile.isFile && gesturesFile.isFile,
            "no index.bin and gestures.json in ${dir.absolutePath}: this run would measure nothing " +
                "and report OK. See " +
                "docs/superpowers/notes/2026-12-20-on-device-suite-real-fixtures.md for how to " +
                "put the fixtures back.",
        )

        val index = assertNotNull(
            SourcedIndex.read(indexFile, FINGERPRINT)?.index(WordPrior.SHIPPED),
            "index.bin was rejected: wrong fingerprint or truncated",
        )
        val records = gesturesFile.inputStream().buffered().use { SwipeHarness.parse(it) }
        assertTrue(records.size > WARMUP, "only ${records.size} gestures; need more than $WARMUP")

        val decoder = SwipeDecoder(index)
        // ART interprets a method before it JITs it, so the first decodes are several times slower
        // than the steady state. A keyboard's first swipe of a session really is that slow, but it
        // is not what a budget is about, and leaving it in would make the median a warm-up artefact.
        SwipeHarness.run(records.take(WARMUP), decoder, index)

        val measured = records.drop(WARMUP)
        val recall = SwipeHarness.run(measured, decoder, index)
        val pruning = SwipeHarness.prune(measured, decoder, index)

        val report = buildString {
            appendLine("# On-device decode measurement")
            appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("android: ${Build.VERSION.RELEASE} (sdk ${Build.VERSION.SDK_INT})")
            appendLine("abi: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("warm-up gestures discarded: $WARMUP")
            appendLine()
            append(recall)
            appendLine()
            append(pruning)
        }
        File(dir, "report.txt").writeText(report)
        assertTrue(recall.samples > 0)
    }

    private companion object {
        const val FINGERPRINT = "recorded-batch-replay"

        /** Enough for ART to have compiled the decode path. The steady state is what the budget is
         *  about; the cold start is its own question. */
        const val WARMUP = 150
    }
}
