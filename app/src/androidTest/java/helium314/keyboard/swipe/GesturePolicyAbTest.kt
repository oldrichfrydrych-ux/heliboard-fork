// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import android.content.pm.ApplicationInfo
import android.os.Build
import android.content.Context
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import helium314.keyboard.latin.dictionary.DictionaryInfoUtils
import helium314.keyboard.swipe.harness.KeyMaps
import helium314.keyboard.swipe.harness.RecordedGesture
import helium314.keyboard.swipe.harness.RecordedPoint
import helium314.keyboard.swipe.harness.SwipeHarness
import helium314.keyboard.swipe.harness.points
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.sqrt
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The native gesture policy against the Kotlin decoder, over the same gestures.
 *
 * Everything the policy has been measured against so far was either a host unit test over pure
 * functions or two adb-driven strokes read off a screenshot. Neither says whether the policy is
 * better or worse than the engine already shipping in this fork, and "it writes Hello now" is not
 * an answer to that.
 *
 * Both engines decode **the same recorded gestures through the same recorded keyboard geometry**.
 * The geometry comes from the recording rather than from the phone's current layout, because the
 * Kotlin engine reads it from the recording and a policy fed the live layout would be answering a
 * different question. The vocabulary cannot be held equal the same way -- the policy walks a real
 * `.dict` trie and the Kotlin engine walks a `WordIndex` -- and the report says so, because it is
 * the one asymmetry a reader has to hold in mind.
 *
 * **These gestures are Olda's own, recorded on this phone**, which is what makes the comparison
 * worth anything; the third-party batches are a different and much weaker instrument. They are
 * also finite and cannot be re-recorded, so nothing here tunes a constant: a number that comes out
 * badly is a finding, not a target.
 *
 * Off unless the fixtures have been pushed, so a run on a bare device passes without them.
 *
 * **Never run this with `./gradlew connectedDebugNoMinifyAndroidTest`.** That task uninstalls the
 * app under test when it finishes, which here is the keyboard someone is using, and it takes the
 * whole data directory with it. It did exactly that once. Install by hand and drive the
 * instrumentation directly; `docs/superpowers/notes/2026-11-29-swipe-replay-signal.md` has the
 * commands.
 */
class GesturePolicyAbTest {

    @Test fun policyAndKotlinEngineOverTheSameGestures() {
        val f = fixtures() ?: return
        val report = StringBuilder(header("Policy against the Kotlin engine"))

        // The same filter SwipeHarness.run applies, so both engines are scored over one set.
        val measured = f.records.drop(WARMUP).filter { it.activeMode && !it.targetWord.isNullOrEmpty() }
        assertTrue(measured.size > 50, "only ${measured.size} labelled gestures after warm-up")

        NativeGesturePolicyRunner(f.context, f.dictionaries).use { policy ->
            // ART interprets before it JITs, and the native side has its own first-call costs
            // (the trie's pages are cold). The steady state is what a budget is about.
            f.records.take(WARMUP).forEach { policy.decode(it) }
            val policyScore = score(measured) { policy.decode(it) }

            val decoder = SwipeDecoder(f.index)
            SwipeHarness.run(f.records.take(WARMUP), decoder, f.index)
            // The harness' own route, so the Kotlin engine is driven exactly as every earlier
            // measurement drove it: one KeyMap per layout, three candidates asked for.
            val keyMaps = KeyMaps()
            val engineScore = score(measured) { record ->
                decoder.decode(record.points(), keyMaps.of(record), max = 3).map { it.word }
            }

            report.appendLine("gestures scored: ${measured.size} (labelled, after $WARMUP warm-up)")
            report.appendLine("policy vocabulary: ${f.dictionaries.joinToString { it.name }}")
            report.appendLine("engine vocabulary: ${f.index.words.size} indexed words")
            report.appendLine()
            report.appendLine("engine        top-1 (95% CI)        top-3 (95% CI)")
            report.appendLine("policy    ${policyScore.line()}")
            report.appendLine("kotlin    ${engineScore.line()}")
            report.appendLine()
            report.appendLine("answered at all: policy ${policyScore.answered}, kotlin ${engineScore.answered}")
            write(f.dir, report)

            assertTrue(policyScore.answered > 0, "the policy answered none of ${measured.size} gestures")
            assertTrue(engineScore.answered > 0, "the Kotlin engine answered none; the fixture is wrong")
        }
    }

    @Test fun latencyPerGestureWithBothLocalesLive() {
        val f = fixtures() ?: return
        assertTrue(f.dictionaries.size >= 2, "only ${f.dictionaries.size} dictionary installed; this phone runs two")
        val report = StringBuilder(header("Policy latency, every installed dictionary live"))

        NativeGesturePolicyRunner(f.context, f.dictionaries).use { policy ->
            f.records.take(WARMUP).forEach { policy.decode(it) }
            val measured = f.records.drop(WARMUP)
            val micros = measured.map { record ->
                val started = System.nanoTime()
                policy.decode(record)
                (System.nanoTime() - started) / 1_000
            }.sorted()

            val p50 = micros[micros.size / 2]
            val p95 = micros[(micros.size * 95) / 100]
            report.appendLine("gestures: ${micros.size}, dictionaries live: ${f.dictionaries.size}")
            report.appendLine("decode us: p50 $p50, p95 $p95, max ${micros.last()}")
            report.appendLine("spec budget: p95 < ${BUDGET_MICROS / 1000} ms")
            report.appendLine(if (debuggable) "native: -O0 (debuggable build); budget not applied" else "native: optimised")
            write(f.dir, report)

            // A debuggable build of this app carries a -O0 native library: AGP passes NDK_DEBUG=1
            // and Application.mk sets no APP_OPTIM, so ndk-build takes that as a debug build.
            // Measured, that costs about 15x -- p95 106.8 ms against 6.8 ms over the same 850
            // gestures -- so holding such a build to the budget would condemn a decoder that is
            // well inside it. The number is still measured and still logged; only the verdict is
            // withheld, because it would be a verdict about the compiler.
            Assume.assumeFalse(
                "native library built -O0 (debuggable build): p95 ${p95 / 1000} ms is not comparable to the budget",
                debuggable,
            )
            assertTrue(
                p95 < BUDGET_MICROS,
                "p95 is ${p95 / 1000} ms, over the ${BUDGET_MICROS / 1000} ms budget (p50 ${p50 / 1000} ms)",
            )
        }
    }

    @Test fun aScribbleIsBoundedWork() {
        val f = fixtures() ?: return
        val report = StringBuilder(header("A scribble"))
        val shape = f.records.first { it.activeMode && !it.targetWord.isNullOrEmpty() }

        // Nobody swipes this, which is the point: a beam that widens with every frame would be
        // found here and nowhere in the recorded set. The path crosses the whole keyboard many
        // times, so almost every frame supports almost every key.
        val scribble = shape.copy(targetWord = null, gesture = zigZag(shape))

        NativeGesturePolicyRunner(f.context, f.dictionaries).use { policy ->
            f.records.take(WARMUP).forEach { policy.decode(it) }
            val started = System.nanoTime()
            val answer = policy.decode(scribble)
            val millis = (System.nanoTime() - started) / 1_000_000

            report.appendLine("points: ${scribble.gesture.size}")
            report.appendLine("decode: $millis ms, suggestions returned: ${answer.size}")
            report.appendLine("bound: ${SCRIBBLE_BOUND_MILLIS} ms")
            write(f.dir, report)

            assertTrue(
                millis < SCRIBBLE_BOUND_MILLIS,
                "a scribble took $millis ms, over the ${SCRIBBLE_BOUND_MILLIS} ms bound",
            )
        }
    }

    /** A path that sweeps the full width of the keyboard, descending, and back up again. */
    private fun zigZag(shape: RecordedGesture): List<RecordedPoint> {
        val width = shape.keyboardInfo.width
        val height = shape.keyboardInfo.height
        val points = ArrayList<RecordedPoint>(SCRIBBLE_POINTS)
        for (i in 0 until SCRIBBLE_POINTS) {
            val sweep = i.toFloat() / (SCRIBBLE_POINTS - 1)
            val across = if ((i / 20) % 2 == 0) (i % 20) / 19f else 1f - (i % 20) / 19f
            points.add(
                RecordedPoint(
                    id = 0,
                    x = (across * (width - 1)).toInt(),
                    y = ((0.15f + 0.7f * sweep) * height).toInt(),
                    millis = i * 8,
                )
            )
        }
        return points
    }

    private fun score(records: List<RecordedGesture>, decode: (RecordedGesture) -> List<String>): Score {
        var top1 = 0
        var top3 = 0
        var answered = 0
        for (record in records) {
            val target = record.targetWord ?: continue
            val answer = decode(record)
            if (answer.isNotEmpty()) answered++
            if (answer.firstOrNull().equals(target, ignoreCase = true)) top1++
            if (answer.take(3).any { it.equals(target, ignoreCase = true) }) top3++
        }
        return Score(records.size, top1, top3, answered)
    }

    private data class Score(val n: Int, val top1: Int, val top3: Int, val answered: Int) {
        fun line(): String = "%s  %s".format(interval(top1, n), interval(top3, n))

        /** Wald, which is what a reader expects and is honest enough at these sample sizes. */
        private fun interval(hits: Int, n: Int): String {
            val p = hits.toFloat() / n
            val half = 1.96f * sqrt(p * (1 - p) / n)
            return "%.3f +- %.3f".format(p, half)
        }
    }

    private class Fixtures(
        val context: Context,
        val dir: File,
        val records: List<RecordedGesture>,
        val index: WordIndex,
        val dictionaries: List<File>,
    )

    private fun fixtures(): Fixtures? {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.filesDir, "swipe")
        val gestures = File(dir, "gestures.json")
        val indexFile = File(dir, "index.bin")
        if (!gestures.isFile || !indexFile.isFile) return null

        // The dictionaries the keyboard itself has installed, not a pushed copy: the policy's
        // vocabulary should be the one a swipe on this phone really meets.
        val dictionaries = DictionaryInfoUtils.getCacheDirectories(context)
            .flatMap { it.listFiles().orEmpty().asIterable() }
            // A main dictionary is "main.dict" when it shipped with the app and "main_<id>.dict"
            // when it was added by hand, which is how the Czech one got here. Both are the
            // vocabulary a swipe meets; taking only one of the two spellings would silently
            // drop a language.
            .filter { it.isFile && it.name.substringBefore("_").substringBefore(".") == DictionaryInfoUtils.DEFAULT_MAIN_DICT }
        if (dictionaries.isEmpty()) return null

        val index = assertNotNull(
            WordIndex.read(indexFile, FINGERPRINT),
            "index.bin was rejected: wrong fingerprint or truncated",
        )
        val records = gestures.inputStream().buffered().use { SwipeHarness.parse(it) }
        assertTrue(records.size > WARMUP, "only ${records.size} gestures; need more than $WARMUP")
        return Fixtures(context, dir, records, index, dictionaries)
    }

    /** True when AGP built this variant debuggable, which here also means a -O0 native library. */
    private val debuggable: Boolean
        get() = (InstrumentationRegistry.getInstrumentation().targetContext.applicationInfo.flags
                and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private fun header(what: String): String = buildString {
        appendLine("# $what")
        appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("android: ${Build.VERSION.RELEASE} (sdk ${Build.VERSION.SDK_INT})")
        appendLine()
    }

    /**
     * Both, deliberately: a non-debuggable build is the one whose latency is worth measuring, and
     * `run-as` cannot read its files directory, so the file alone would be unreadable exactly when
     * the number matters most.
     */
    private fun write(dir: File, report: StringBuilder) {
        File(dir, "ab-report.txt").appendText(report.toString() + "\n")
        report.toString().lineSequence().forEach { Log.i(TAG, it) }
    }

    private companion object {
        const val TAG = "TactusAb"

        const val FINGERPRINT = "recorded-batch-replay"

        /** Matches the other on-device measurements, so the three are comparable. */
        const val WARMUP = 150

        /** The spec's budget for a swipe to feel immediate. */
        const val BUDGET_MICROS = 50_000L

        const val SCRIBBLE_POINTS = 240
        const val SCRIBBLE_BOUND_MILLIS = 500L
    }
}
