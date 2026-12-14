// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import android.content.pm.ApplicationInfo
import android.os.Build
import android.content.Context
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import helium314.keyboard.latin.dictionary.DictionaryFactory
import helium314.keyboard.latin.dictionary.DictionaryInfoUtils
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.getSecondaryLocales
import helium314.keyboard.latin.utils.locale
import helium314.keyboard.swipe.harness.KeyMaps
import helium314.keyboard.swipe.harness.RecordedGesture
import helium314.keyboard.swipe.harness.RecordedPoint
import helium314.keyboard.swipe.harness.SwipeHarness
import helium314.keyboard.swipe.harness.points
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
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
 * **These gestures are the HeliBoard Gesture Data Project's Czech batches**, recorded by other
 * people on other devices -- `DeviceFixtureWriterTest` parses those batches and slices the first
 * thousand labelled records from them. They are not Olda's own swipes, as this comment claimed
 * until 2026-12-13, so no number here says anything yet about how either decoder handles his hand.
 * What they do support is the comparison, because both engines replay the same strokes against the
 * same recorded geometry. They are also the only labelled set there is, and they are the test set,
 * so nothing here tunes a constant: a number that comes out badly is a finding, not a target.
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

    /**
     * The one test here that asserts about the build rather than the decoder. Every latency figure
     * this class reports is meaningless on a debuggable build, because AGP then passes NDK_DEBUG=1
     * and the native library comes out -O0 -- about 15x slower, measured. The latency test itself
     * only withholds its verdict in that case, which is easy to read past in a log; this one fails,
     * so a run that cannot produce a usable number says so in one line.
     */
    @Test fun theLibraryUnderTestWasBuiltOptimised() {
        assertTrue(
            !debuggable,
            "the app under test is debuggable, so its native library is -O0 and no latency number " +
                "from this run is comparable to anything. Build the instrumentation against a " +
                "non-debuggable variant (testBuildType in app/build.gradle.kts).",
        )
    }

    // A record with no points returns before the decode loop, and the per-dictionary timings are
    // cleared inside that loop. In the wrong order, lastDecodeNanos hands back the previous record's
    // figures for a gesture that was never decoded, and the latency report adds them again as a fresh
    // sample -- against a summed figure of zero for that same record. The per-dictionary split is
    // what the committed dial comment cites, so it has to be the figures of the record it names.
    @Test fun anEmptyGestureLeavesNoTimingsBehind() {
        val f = fixtures() ?: return
        NativeGesturePolicyRunner(f.context, f.dictionaries).use { policy ->
            val real = f.records.first { it.gesture.isNotEmpty() }
            policy.decode(real)
            assertTrue(policy.lastDecodeNanos.isNotEmpty(), "a real gesture should time every dictionary")

            policy.decode(real.copy(gesture = emptyList()))
            assertTrue(
                policy.lastDecodeNanos.isEmpty(),
                "an empty gesture left " + policy.lastDecodeNanos.size + " stale timing(s) behind",
            )
        }
    }

    @Test fun latencyPerGestureWithBothLocalesLive() {
        val f = fixtures() ?: return
        assertTrue(f.dictionaries.size >= 2, "only ${f.dictionaries.size} dictionary installed; this phone runs two")
        val report = StringBuilder(header("Policy latency, every installed dictionary live"))

        NativeGesturePolicyRunner(f.context, f.dictionaries).use { policy ->
            f.records.take(WARMUP).forEach { policy.decode(it) }
            val measured = f.records.drop(WARMUP)
            val perDictionary = List(f.dictionaries.size) { ArrayList<Long>() }

            // What a swipe waits for is the slowest LOCALE, not the sum of every dictionary.
            // DictionaryFacilitatorImpl.getSuggestionResults hands each locale's DictionaryGroup to
            // its own thread and joins them on a CountDownLatch, and the gesture decoder lives
            // inside each Dictionary -- dictionary.cpp builds mGestureSuggest per dictionary -- so
            // cs and en-US decode concurrently on this phone. Dictionary types *within* one locale
            // still run in sequence, which is why this sums inside a group and takes the maximum
            // across groups rather than assuming one dictionary per group.
            //
            // Until 2026-12-14 this asserted the plain sum, and said in a comment that the sum was
            // what the phone waits for. It is not: over the 2026-11-29 set the sum reads p95 39.6 ms
            // while the two beams are 21.5 and 18.1, so the budget was held against a figure nearly
            // twice the real wait. Every latency decision taken against it was correspondingly
            // pessimistic.
            val localeOfDictionary = f.dictionaries.map { it.parentFile?.name ?: "?" }
            val localeGroups = localeOfDictionary.indices.groupBy { localeOfDictionary[it] }

            val waited = ArrayList<Long>(measured.size)
            val sequential = ArrayList<Long>(measured.size)
            measured.forEach { record ->
                val started = System.nanoTime()
                policy.decode(record)
                sequential.add((System.nanoTime() - started) / 1_000)
                val perDict = policy.lastDecodeNanos.map { it / 1_000 }
                assertTrue(
                    perDict.size == f.dictionaries.size,
                    "got ${perDict.size} timings for ${f.dictionaries.size} dictionaries",
                )
                perDict.forEachIndexed { i, us -> perDictionary[i].add(us) }
                waited.add(localeGroups.values.maxOf { group -> group.sumOf { perDict[it] } })
            }
            val micros = waited.sorted()
            val sequentialSorted = sequential.sorted()

            val p50 = micros[micros.size / 2]
            val p95 = micros[(micros.size * 95) / 100]
            report.appendLine("gestures: ${micros.size}, dictionaries live: ${f.dictionaries.size}")
            report.appendLine(
                "locale groups, decoded concurrently: " +
                    localeGroups.entries.joinToString { (locale, idx) -> "$locale(${idx.size})" }
            )
            report.appendLine("decode us, slowest locale group, which is the wait: p50 $p50, p95 $p95, max ${micros.last()}")
            report.appendLine("spec budget: p95 < ${BUDGET_MICROS / 1000} ms")
            // Reported, not asserted: it is what this harness measures end to end, and the gap
            // between the two says how much the locales overlap. It is not what a swipe waits for.
            report.appendLine(
                "decode us, every dictionary summed in sequence (harness, not the wait): " +
                    "p50 ${sequentialSorted[sequentialSorted.size / 2]}, " +
                    "p95 ${sequentialSorted[(sequentialSorted.size * 95) / 100]}"
            )

            // Per dictionary, because both figures above hide which beam is slow: a change to the
            // decoder would arrive smeared across the total instead of in the row that owns it.
            report.appendLine("decode us per dictionary:")
            val beams = f.dictionaries.mapIndexed { i, file ->
                val sorted = perDictionary[i].sorted()
                val beamP95 = sorted[(sorted.size * 95) / 100]
                report.appendLine(
                    "  %-24s p50 %6d  p95 %6d".format(file.name, sorted[sorted.size / 2], beamP95)
                )
                file.name to beamP95
            }
            val slowest = beams.maxByOrNull { it.second }
            report.appendLine("slowest single beam: ${slowest?.first} at p95 ${slowest?.second} us")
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

    /**
     * How much of the answer each engine's vocabulary could hold at all.
     *
     * The A/B's two engines never searched the same word list, and this measures that gap rather
     * than noting it. The Kotlin engine's index comes from `SwipeHarness.indexFrom`, which puts
     * *every record's own target word* into it — so its vocabulary contains the answer to every
     * gesture in this set by construction, which the assertion at the end pins. The policy walks
     * the phone's real `.dict` tries, built from a corpus that never saw this recording.
     *
     * A target the trie does not hold cannot come back at any beam width, so the policy's figure
     * here is a **ceiling** on its top-k, not a prediction of it: holding a word does not make it
     * reachable from the stroke. Case is folded because the A/B compares with `ignoreCase`;
     * diacritics are not, because the A/B demands them in the answer.
     */
    @Test fun theTwoEnginesDidNotSearchTheSameVocabulary() {
        val f = fixtures() ?: return
        val report = StringBuilder(header("What each vocabulary could hold"))

        // The same set the A/B scores, so the two reports are about one population.
        val measured = f.records.drop(WARMUP).filter { it.activeMode && !it.targetWord.isNullOrEmpty() }
        assertTrue(measured.size > 50, "only ${measured.size} labelled gestures after warm-up")
        val targets = measured.mapNotNull { it.targetWord }
        val distinct = targets.distinct()

        val indexed = f.index.words.mapTo(HashSet()) { it.word.lowercase(Locale.ROOT) }
        val indexHits = targets.count { it.lowercase(Locale.ROOT) in indexed }

        NativeGesturePolicyRunner(f.context, f.dictionaries).use { policy ->
            val exact = targets.count { policy.holdsWordExactly(it) }
            val anyCase = targets.count { policy.holdsWord(it) }
            val missing = distinct.filterNot { policy.holdsWord(it) }

            report.appendLine("targets: ${targets.size}, of which ${distinct.size} distinct")
            report.appendLine("dictionaries: ${f.dictionaries.joinToString { "${it.parentFile?.name}/${it.name}" }}")
            report.appendLine()
            // A perfect score is a reason to doubt the instrument before believing it. None of
            // these is a word in any language this phone holds; if the trie claims them,
            // isInDictionary is not answering the question this test reads it as answering.
            val nonsense = listOf("qzxwvkj", "zzzzzzzz", "xkcdqq", "ňňňňňň", "ŧŧŧŧŧ", "aaaaaaaaaaa")
            val claimed = nonsense.filter { policy.holdsWord(it) }
            report.appendLine("negative control: ${nonsense.size - claimed.size} of ${nonsense.size} nonsense strings absent, as they should be")
            if (claimed.isNotEmpty()) report.appendLine("  WRONGLY CLAIMED: ${claimed.joinToString(", ")}")
            report.appendLine()
            report.appendLine("vocabulary                          holds the target (95% CI)")
            report.appendLine("engine index, ${f.index.words.size} words".padEnd(36) + interval(indexHits, targets.size))
            report.appendLine("policy .dict, exact spelling".padEnd(36) + interval(exact, targets.size))
            report.appendLine("policy .dict, any case form".padEnd(36) + interval(anyCase, targets.size))
            report.appendLine()
            report.appendLine("The policy line is a ceiling on its top-k: a word the trie does not")
            report.appendLine("hold cannot come back, and one it holds need not be reachable.")
            report.appendLine()
            report.appendLine("beyond the policy's vocabulary: ${missing.size} of ${distinct.size} distinct targets")
            report.appendLine(missing.take(40).joinToString(", "))

            write(f.dir, report)

            assertTrue(
                claimed.isEmpty(),
                "isInDictionary claims nonsense is in the dictionary, so the coverage figure means nothing: $claimed",
            )
            // Not a tuned threshold: indexFrom() inserts every record's target, so anything less
            // than all of them means the fixture is not what the A/B was read as measuring.
            assertTrue(
                indexHits == targets.size,
                "the engine's index was built from these records, yet holds only $indexHits of ${targets.size} targets",
            )
        }
    }

    /**
     * Where the right word sits in the policy's own list, and how that depends on the word.
     *
     * The vocabulary measurement above closed the cheap explanation: every target is in the
     * phone's tries, so nothing is missing before the search starts. That leaves two places the
     * answer can be lost, and they call for different work. Either the beam reaches the word and
     * the strip cuts it off below rank three — a ranking problem, which more candidates would
     * expose — or the beam never reaches it, and no amount of list is going to help.
     *
     * `max` only truncates after the native side has answered, so asking for a thousand asks for
     * everything it was willing to return. How long those lists actually are is reported too: a
     * decoder that hands back three candidates makes "top-3" and "everything it found" the same
     * measurement, and the distinction this test rests on would be empty.
     *
     * The table by target length is the signature. A beam that is not walking deep enough loses
     * long words and keeps short ones, and a flat column would rule that out — neither of which a
     * single recall figure can show.
     */
    @Test fun howDeepTheAnswerSitsWhenItComesBackAtAll() {
        val f = fixtures() ?: return
        val report = StringBuilder(header("Where the answer sits in the policy's list"))

        val measured = f.records.drop(WARMUP).filter { it.activeMode && !it.targetWord.isNullOrEmpty() }
        assertTrue(measured.size > 50, "only ${measured.size} labelled gestures after warm-up")

        NativeGesturePolicyRunner(f.context, f.dictionaries).use { policy ->
            f.records.take(WARMUP).forEach { policy.decode(it) }

            val lengths = ArrayList<Int>(measured.size)
            val ranks = ArrayList<Int>(measured.size)
            val targetLengths = ArrayList<Int>(measured.size)
            // The candidates a missed gesture came back with, so the shape of a miss is visible
            // and not only its count.
            val missCandidateLengths = ArrayList<Int>()
            val missTargetLengths = ArrayList<Int>()
            for (record in measured) {
                val target = record.targetWord ?: continue
                val answer = policy.decode(record, max = 1000)
                lengths.add(answer.size)
                targetLengths.add(target.length)
                val at = answer.indexOfFirst { it.equals(target, ignoreCase = true) }
                ranks.add(at)
                if (at < 0) {
                    missTargetLengths.add(target.length)
                    answer.forEach { missCandidateLengths.add(it.length) }
                }
            }

            val n = ranks.size
            fun within(k: Int) = ranks.count { it in 0 until k }
            report.appendLine("gestures scored: $n (labelled, after $WARMUP warm-up)")
            report.appendLine("candidates returned per gesture: median ${median(lengths)}, max ${lengths.max()}")
            report.appendLine()
            report.appendLine("the target is somewhere in the first   hits (95% CI)")
            for (k in listOf(1, 3, 10, 30)) {
                report.appendLine("  $k".padEnd(38) + interval(within(k), n))
            }
            report.appendLine("  anywhere in the list".padEnd(38) + interval(ranks.count { it >= 0 }, n))
            report.appendLine()
            report.appendLine("If the last line sits near top-3, the beam is not holding the word and")
            report.appendLine("a longer list cannot help. If it sits well above, the strip is cutting")
            report.appendLine("off an answer the beam already had.")
            report.appendLine()

            report.appendLine("target length   gestures   anywhere in the list        top-3")
            for (bucket in listOf(2..3, 4..5, 6..7, 8..9, 10..40)) {
                val inBucket = targetLengths.indices.filter { targetLengths[it] in bucket }
                if (inBucket.isEmpty()) continue
                val any = inBucket.count { ranks[it] >= 0 }
                val three = inBucket.count { ranks[it] in 0..2 }
                val label = if (bucket.last > 20) "${bucket.first}+" else "${bucket.first}-${bucket.last}"
                report.appendLine(
                    label.padEnd(16) + inBucket.size.toString().padEnd(11) +
                        interval(any, inBucket.size).padEnd(28) + interval(three, inBucket.size)
                )
            }
            report.appendLine()
            report.appendLine("a miss: target length median ${if (missTargetLengths.isEmpty()) 0 else median(missTargetLengths)}, " +
                "the candidates it got back median ${if (missCandidateLengths.isEmpty()) 0 else median(missCandidateLengths)}")
            report.appendLine("everything: target length median ${median(targetLengths)}")

            write(f.dir, report)
        }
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
    }

    /**
     * Put the bundled dictionaries on disk for the languages this phone has enabled.
     *
     * The app deletes every extracted dictionary except *user.dict whenever versionCode changes
     * (AppUpgrade.kt), versionCode here is the commit count, and a bundled one comes back only when
     * something asks for that locale. Nothing in a headless instrumentation ever does, so after any
     * install from a new commit this ran against whatever survived -- on 2026-12-14 that was the
     * Czech user dictionary alone, for an hour, before anyone noticed the English one had gone.
     *
     * It asks for exactly the locales the keyboard would: every enabled subtype plus its secondary
     * locales, which is what DictionaryFacilitatorImpl.getUsedLocales collects. Extracting more than
     * that would measure a vocabulary this phone does not actually swipe against, which is the whole
     * thing the fixture is careful about elsewhere.
     */
    private fun extractBundledDictionaries(context: Context) {
        runCatching {
            SubtypeSettings.init(context)
            SubtypeSettings.getEnabledSubtypes(true)
                .flatMap { listOf(it.locale()) + getSecondaryLocales(it.extraValue) }
                .distinct()
                .forEach { locale ->
                    // Opening is what extracts; the dictionaries this test measures with are opened
                    // separately from the files, so these are closed again right away.
                    DictionaryFactory.getMainDictsForLocale(context, locale, false)
                        .forEach { it.close() }
                }
        }.onFailure { Log.w(TAG, "could not extract the bundled dictionaries", it) }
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
        val dir = fixtureDir(context) ?: return null
        val gestures = File(dir, "gestures.json")
        val indexFile = File(dir, "index.bin")

        // Before listing them, because a bundled dictionary may not be on disk yet.
        extractBundledDictionaries(context)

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

    /**
     * Where the pushed fixture is, and where the report goes back.
     *
     * The app's own files directory comes first, so every measurement taken before 2026-12-13
     * replays from exactly where it did. It is also unreachable on the build whose latency is worth
     * measuring: `run-as` refuses a package that is not debuggable, so nothing can write there. The
     * external files directory takes a plain `adb push` whatever the build, which is why it is the
     * second place looked in rather than the only one.
     */
    private fun fixtureDir(context: Context): File? = listOfNotNull(
        File(context.filesDir, "swipe"),
        context.getExternalFilesDir(null)?.let { File(it, "swipe") },
    ).firstOrNull { File(it, "gestures.json").isFile && File(it, "index.bin").isFile }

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
        // Which of the two fixture directories this run used. On a non-debuggable build the internal
        // one cannot be read back with `run-as`, so a reader who only has logcat still learns where
        // the numbers came from -- and a run that quietly found no fixture at all cannot be mistaken
        // for one that did.
        report.appendLine("fixture: " + dir.absolutePath)
        // The first write of a run replaces the file, the rest of the run's tests append to it.
        // It used to always append, so the file accumulated across runs and a pulled copy held
        // several runs' sections interleaved -- which on 2026-12-14 meant one report containing two
        // runs, one of them measured with a latency metric that has since been corrected. Harmless
        // that day only because the accuracy figures happened to be identical.
        val file = File(dir, "ab-report.txt")
        if (reportStarted.compareAndSet(false, true)) file.writeText(report.toString() + "\n")
        else file.appendText(report.toString() + "\n")
        report.toString().lineSequence().forEach { Log.i(TAG, it) }
    }

    private companion object {
        const val TAG = "TactusAb"

        /** False until this run writes its first section; see [write]. One process per run. */
        val reportStarted = AtomicBoolean(false)

        const val FINGERPRINT = "recorded-batch-replay"

        /** Matches the other on-device measurements, so the three are comparable. */
        const val WARMUP = 150

        /** The spec's budget for a swipe to feel immediate. */
        const val BUDGET_MICROS = 50_000L

        const val SCRIBBLE_POINTS = 240
        const val SCRIBBLE_BOUND_MILLIS = 500L
    }
}

/** Wald, which is what a reader expects and is honest enough at these sample sizes. */
private fun interval(hits: Int, n: Int): String {
    val p = hits.toFloat() / n
    val half = 1.96f * sqrt(p * (1 - p) / n)
    return "%.3f +- %.3f".format(p, half)
}

/** The middle value, which for an even count is the lower of the two: no interpolation on ranks. */
private fun median(values: List<Int>): Int = values.sorted()[values.size / 2]
