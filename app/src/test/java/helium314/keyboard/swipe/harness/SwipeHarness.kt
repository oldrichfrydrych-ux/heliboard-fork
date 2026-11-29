// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.SwipeDecoder
import helium314.keyboard.swipe.WordIndex
import kotlinx.serialization.json.Json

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
        appendLine("NB: desktop JVM timings; the spec's <50ms budget is a phone budget.")
    }
}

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
        val usable = records.filter { it.activeMode && !it.targetWord.isNullOrEmpty() }
        val skipped = records.size - usable.size
        if (usable.isEmpty()) return HarnessReport(0, skipped, 0f, 0f, 0, 0, 0, index.words.size)

        var firstHits = 0
        var topThreeHits = 0
        val times = ArrayList<Long>(usable.size)
        for (record in usable) {
            // Built outside the timed region: the real decoder builds a KeyMap once per layout,
            // not once per decode.
            val keyMap = record.keyMap()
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
