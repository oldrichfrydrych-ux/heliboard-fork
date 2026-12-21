// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.IndexBuilder
import helium314.keyboard.swipe.IndexedWord
import helium314.keyboard.swipe.PruneStage
import helium314.keyboard.swipe.PruneTuning
import helium314.keyboard.swipe.ScoreWeights
import helium314.keyboard.swipe.SwipeDecoder
import helium314.keyboard.swipe.WordIndex
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.InputStream

/**
 * What a run of the harness says.
 *
 * Times are in **microseconds** and reported as a tail, not just a median: a latency budget is
 * about the worst decode during a gesture, and a median of 20 ms with a p95 of 180 ms is a failed
 * budget reported as a pass. [skipped] is how many records were not counted, so a few hundred
 * recordings quietly reduced to a handful is visible rather than inferred.
 */
data class HarnessReport(
    val samples: Int,
    val skipped: Int,
    val top1: Float,
    val top3: Float,
    val medianMicros: Long,
    val p95Micros: Long,
    val maxMicros: Long,
    val indexWords: Int,
) {
    /** What the baseline note records. The caveat is part of the number: this ran on a desktop
     *  JVM, which is several times faster than the phone the 50 ms budget is about. */
    override fun toString(): String = buildString {
        appendLine("samples=$samples skipped=$skipped indexWords=$indexWords")
        appendLine("top1=$top1 top3=$top3")
        appendLine("median=${medianMicros}us p95=${p95Micros}us max=${maxMicros}us")
        appendLine("NB: times are from whichever machine ran this; the <50ms budget is a phone one.")
    }
}

/**
 * What pruning actually removed.
 *
 * [stages] totals every (gesture, word) pair across the whole set, so each stage's share is a share
 * of real work avoided. The survivor distribution is reported as a tail, like the timings: the
 * worst gesture is what the budget has to survive, and a set where the typical gesture scores 200
 * words while one scores 40 000 is a set that will stutter exactly once per sentence.
 */
data class PruneReport(
    val gestures: Int,
    val indexWords: Int,
    val stages: Map<PruneStage, Long>,
    val survivorsMedian: Int,
    val survivorsP95: Int,
    val survivorsMax: Int,
    val medianMicros: Long,
    val p95Micros: Long,
    val maxMicros: Long,
    val keyTestsMedian: Int,
    val keyTestsMax: Int,
    /** How many distinct keyboard geometries the replayed records carry. A device has one at a
     *  time; a recorded set can have as many as it has contributors, and anything the decoder
     *  caches per layout is worthless here in proportion to this number. */
    val layouts: Int,
) {
    override fun toString(): String = buildString {
        val total = stages.values.sum().coerceAtLeast(1)
        appendLine("gestures=$gestures indexWords=$indexWords pairs=${stages.values.sum()}")
        for ((stage, count) in stages) {
            appendLine("  %-12s %10d  %5.2f%%".format(stage.name, count, 100.0 * count / total))
        }
        appendLine("scored per gesture: median=$survivorsMedian p95=$survivorsP95 max=$survivorsMax")
        appendLine("gates alone: median=${medianMicros}us p95=${p95Micros}us max=${maxMicros}us")
        appendLine("distinct recorded layouts: $layouts (a device has one)")
        appendLine("key-gate distance tests: median=$keyTestsMedian max=$keyTestsMax" +
            " (a linear scan would be up to ${2 * indexWords})")
    }
}

/**
 * One point of a scoring-weight sweep: the weights, and how the decoder did with them.
 *
 * The timings come along as a control. Weights change which word wins, never which words are
 * scored — the gates never look at them — so a sweep whose decode time moves is a sweep that
 * changed something it was not supposed to.
 */
data class WeightRow(
    val weights: ScoreWeights,
    val top1: Float,
    val top3: Float,
    val medianMicros: Long,
    val p95Micros: Long,
)

/**
 * Replays recorded swipes through the decoder and reports how it did.
 *
 * This is the arbiter of every tuning constant in the engine: the sample count, the pruning
 * radius, the length slack, the vocabulary cap and the three scoring weights are starting values
 * until this says otherwise. It runs on the JVM because a recorded gesture carries its own
 * keyboard geometry, so no device is needed to measure.
 */
object SwipeHarness {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): List<RecordedGesture> = json.decodeFromString(text)

    /** Streamed rather than read into a string first: a batch expands to tens of megabytes, and
     *  holding the whole JSON text *and* the parsed objects at once is the difference between a run
     *  that fits in a default heap and one that does not. */
    @OptIn(ExperimentalSerializationApi::class)
    fun parse(stream: InputStream): List<RecordedGesture> = json.decodeFromStream(stream)

    /** The other direction, for handing a slice of gestures to the on-device measurement. */
    fun encode(records: List<RecordedGesture>): String = json.encodeToString(records)

    /**
     * The vocabulary a batch carries with it, as an index.
     *
     * A `.dict` cannot be opened on the JVM, so a replay cannot use [IndexBuilder.fromDictionaryFile]
     * — the index has to come out of the recording. Target words go in because a target the index
     * does not hold is a guaranteed miss that measures nothing, and the recorded suggestions go in
     * as distractors.
     *
     * [uniformPrior] decides what is being measured. On, every word carries the same prior and the
     * replay measures shape and location alone. Off, the prior is each word's rank by how often the
     * batch mentions it, which is this recording's own frequency count and not a language model —
     * so neither setting is the prior the shipped engine will have.
     */
    /**
     * The records a measurement may be computed from: active mode, and carrying a target word.
     *
     * Public because the split between warm-up and measured has to be taken from this list rather
     * than from the raw file. Two measurements that drop the same 150 raw records discard different
     * gestures as soon as one unlabelled record sits in that window, and both still report the same
     * warm-up count -- the disagreement then looks like a model difference.
     */
    fun usable(records: List<RecordedGesture>): List<RecordedGesture> =
        records.filter { it.activeMode && !it.targetWord.isNullOrEmpty() }

    /**
     * How many candidates the decoder offers per scored gesture, on average.
     *
     * The other half of what a minimum score costs. A floor that keeps recall but empties the strip
     * has still taken something away — and a floor's whole purpose is to offer *nothing* for a
     * gesture that was not a word, so this is the number that shows it working.
     */
    fun offeredPerGesture(records: List<RecordedGesture>, decoder: SwipeDecoder): Float {
        val usable = SwipeHarness.usable(records)
        if (usable.isEmpty()) return 0f
        val keyMaps = KeyMaps()
        var offered = 0
        for (record in usable) {
            offered += decoder.decode(record.points(), keyMaps.of(record), 3).size
        }
        return offered.toFloat() / usable.size
    }

    /**
     * Replays the same records once per set of weights, so the scoring weights can be chosen by
     * measurement rather than by argument.
     *
     * Two things about the arguments are why this exists as a function of its own.
     *
     * **[index] must carry a real prior.** Build it with `indexFrom(records, uniformPrior = false)`.
     * Under a uniform prior every word's prior is the same number, so the prior channel contributes
     * a constant and its weight cannot change any ranking — a uniform-prior weight sweep measures
     * nothing at all, however many points it prints.
     *
     * **[tuning] has no default, so the caller owns the floor.** A score is a weighted mean that
     * includes the word's prior, and most words in an index carry a low one, so a prior-heavy
     * weighting pulls the winning score down toward [PruneTuning.minimumScore] and the floor
     * rejects the very candidates that weighting promoted. Swept at a floor, that reads as "a high
     * prior weight is bad" when what happened is that a gate ate it. Sweep at
     * `PruneTuning(minimumScore = 0f)` for what the combiner can reach, and at the shipped tuning
     * for what a phone would do; the pair of figures is the honest answer.
     *
     * Rows come back in [grid]'s own order, each naming the point it was run at.
     */
    fun weightSweep(
        records: List<RecordedGesture>,
        index: WordIndex,
        grid: List<ScoreWeights>,
        tuning: PruneTuning,
    ): List<WeightRow> = grid.map { weights ->
        val report = run(records, SwipeDecoder(index, weights = weights, tuning = tuning), index)
        WeightRow(
            weights = weights,
            top1 = report.top1,
            top3 = report.top3,
            medianMicros = report.medianMicros,
            p95Micros = report.p95Micros,
        )
    }

    fun indexFrom(records: List<RecordedGesture>, uniformPrior: Boolean): WordIndex {
        val counts = HashMap<String, Int>()
        for (record in records) {
            record.targetWord?.takeIf { it.isNotEmpty() }?.let { counts.merge(it, 1, Int::plus) }
            for (suggestion in record.suggestions) {
                if (suggestion.word.isNotEmpty()) counts.merge(suggestion.word, 1, Int::plus)
            }
        }
        if (uniformPrior) return WordIndex(counts.keys.map { IndexedWord(it, 1f) })
        return WordIndex(IndexBuilder.fromProbabilities(counts.toList(), counts.size))
    }

    /**
     * How much of the index each gate removes, over the same records [run] scores.
     *
     * The latency case for this decoder is that almost nothing reaches the scorer. That is a
     * measurement, and this is it — through the decoder's own gate, so it cannot drift from what
     * the hot loop does.
     */
    fun prune(records: List<RecordedGesture>, decoder: SwipeDecoder, index: WordIndex): PruneReport {
        val usable = SwipeHarness.usable(records)
        val totals = LinkedHashMap<PruneStage, Long>()
        for (stage in PruneStage.entries) totals[stage] = 0L
        if (usable.isEmpty()) return PruneReport(0, index.words.size, totals, 0, 0, 0, 0, 0, 0, 0, 0, 0)

        val keyMaps = KeyMaps()
        val survivors = ArrayList<Int>(usable.size)
        val times = ArrayList<Long>(usable.size)
        val keyTests = ArrayList<Int>(usable.size)
        for (record in usable) {
            // The key map is built outside the timed region, as in `run`: the real decoder builds
            // one per layout, not one per decode.
            val keyMap = keyMaps.of(record)
            val points = record.points()
            val started = System.nanoTime()
            val work = decoder.pruneWork(points, keyMap)
            times.add((System.nanoTime() - started) / 1_000)
            for ((stage, count) in work.stages) totals[stage] = totals.getValue(stage) + count
            survivors.add(work.stages[PruneStage.SURVIVED] ?: 0)
            keyTests.add(work.keyTests)
        }
        survivors.sort()
        times.sort()
        keyTests.sort()
        return PruneReport(
            gestures = usable.size,
            indexWords = index.words.size,
            stages = totals,
            survivorsMedian = survivors[survivors.size / 2],
            survivorsP95 = survivors[((survivors.size - 1) * 95) / 100],
            survivorsMax = survivors.last(),
            medianMicros = times[times.size / 2],
            p95Micros = times[((times.size - 1) * 95) / 100],
            maxMicros = times.last(),
            keyTestsMedian = keyTests[keyTests.size / 2],
            keyTestsMax = keyTests.last(),
            layouts = keyMaps.size,
        )
    }

    /**
     * Decodes every usable record and counts how often the decoder put the recorded word first,
     * and in the first three.
     *
     * **Only active-mode records count.** In background mode the recorder adjusts the target word
     * to whatever suggestion matched, so the label is some engine's own output — measuring against
     * it would measure agreement with whatever decoded the gesture rather than correctness.
     * Records with no target word are skipped for the same reason.
     */
    fun run(records: List<RecordedGesture>, decoder: SwipeDecoder, index: WordIndex): HarnessReport {
        val usable = SwipeHarness.usable(records)
        val skipped = records.size - usable.size
        if (usable.isEmpty()) return HarnessReport(0, skipped, 0f, 0f, 0, 0, 0, index.words.size)

        val keyMaps = KeyMaps()
        var firstHits = 0
        var topThreeHits = 0
        val times = ArrayList<Long>(usable.size)
        for (record in usable) {
            // Built outside the timed region: the real decoder builds a KeyMap once per layout,
            // not once per decode.
            val keyMap = keyMaps.of(record)
            val points = record.points()
            val started = System.nanoTime()
            val candidates = decoder.decode(points, keyMap, max = 3)
            times.add((System.nanoTime() - started) / 1_000)
            val target = record.targetWord!!
            if (candidates.firstOrNull()?.word.equals(target, ignoreCase = true)) firstHits++
            if (candidates.any { it.word.equals(target, ignoreCase = true) }) topThreeHits++
        }
        times.sort()
        return HarnessReport(
            samples = usable.size,
            skipped = skipped,
            top1 = firstHits.toFloat() / usable.size,
            top3 = topThreeHits.toFloat() / usable.size,
            medianMicros = times[times.size / 2],
            p95Micros = times[((times.size - 1) * 95) / 100],
            maxMicros = times.last(),
            indexWords = index.words.size,
        )
    }
}
