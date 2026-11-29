// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.SwipeDecoder
import helium314.keyboard.swipe.WordIndex
import kotlinx.serialization.json.Json

/** What a run of the harness says. The four numbers the spec sets targets for, plus the sample
 *  count, because a percentage over forty swipes is noise. */
data class HarnessReport(
    val samples: Int,
    val top1: Float,
    val top3: Float,
    val medianMillis: Long,
    val indexWords: Int,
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

    /**
     * Decodes every labelled record and counts how often [index]'s decoder put the recorded word
     * first, and in the first three.
     *
     * Records with no target word are skipped rather than counted as failures: in background mode
     * the label is whatever engine produced the word, which says nothing about ours.
     */
    fun run(records: List<RecordedGesture>, decoder: SwipeDecoder, index: WordIndex): HarnessReport {
        val labelled = records.filter { !it.targetWord.isNullOrEmpty() }
        if (labelled.isEmpty()) return HarnessReport(0, 0f, 0f, 0, index.words.size)

        var firstHits = 0
        var topThreeHits = 0
        val times = ArrayList<Long>(labelled.size)
        for (record in labelled) {
            val started = System.nanoTime()
            val candidates = decoder.decode(record.points(), record.keyMap(), max = 3)
            times.add((System.nanoTime() - started) / 1_000_000)
            val target = record.targetWord!!
            if (candidates.firstOrNull()?.word.equals(target, ignoreCase = true)) firstHits++
            if (candidates.any { it.word.equals(target, ignoreCase = true) }) topThreeHits++
        }
        times.sort()
        return HarnessReport(
            samples = labelled.size,
            top1 = firstHits.toFloat() / labelled.size,
            top3 = topThreeHits.toFloat() / labelled.size,
            medianMillis = times[times.size / 2],
            indexWords = index.words.size,
        )
    }
}
