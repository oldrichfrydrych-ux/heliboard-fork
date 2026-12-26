// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.harness

import helium314.keyboard.swipe.IndexBuilder
import helium314.keyboard.swipe.PruneTuning
import helium314.keyboard.swipe.ScoreWeights
import helium314.keyboard.swipe.SourcedIndex
import helium314.keyboard.swipe.SwipeDecoder
import helium314.keyboard.swipe.WordIndex
import helium314.keyboard.swipe.WordPrior
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Which way of turning a dictionary frequency into a prior decodes best, on real dictionaries.
 *
 * Off unless `SWIPE_SOURCED_INDEX` (from `SourcedIndexOnDeviceTest`), `SWIPE_REAL_GESTURES` (the
 * 1 000 every earlier tuning used), `SWIPE_CS_DIR` and `SWIPE_EN_DIR` (whole recorded batches) are
 * set. Chooses on the first set and confirms, once, on recordings nothing was ever tuned on.
 */
class WordPriorComparisonTest {

    /** Hits per gesture, so two runs can be paired. */
    private class Hits(val top1: BooleanArray, val top3: BooleanArray)

    private data class Point(val formula: String, val weight: Float)

    private fun env(name: String) = System.getenv(name)?.takeIf { it.isNotBlank() }?.let(::File)

    @Test fun compareTheFormulas() {
        val indexFile = env("SWIPE_SOURCED_INDEX") ?: return
        val gesturesFile = env("SWIPE_REAL_GESTURES") ?: return
        val csDir = env("SWIPE_CS_DIR") ?: return
        val enDir = env("SWIPE_EN_DIR") ?: return

        val stored = SourcedIndex.read(indexFile, RealIndexFixture.SOURCED_FINGERPRINT)
            ?: error("${indexFile.name} is not an index this comparison can read")
        val indexes = LinkedHashMap<String, WordIndex>()
        indexes[TODAY] = todaysIndex(stored)
        for (formula in WordPrior.entries) {
            indexes[formula.name] = stored.index(formula, IndexBuilder.DEFAULT_CAP)
        }

        val tuned = gesturesFile.inputStream().buffered().use { SwipeHarness.parse(it) }
            .let(::usableRecords)
        val measured = tuned.drop(RealIndexFixture.WARMUP)

        // The tuning slice was the first 1 000 usable records, so what follows it is untouched.
        val czech = batchesIn(csDir).flatMap { SwipeHarness.usable(parseZstBatch(it)) }
        assertEquals(
            czech.take(tuned.size).map { it.targetWord }.sortedBy { it },
            tuned.map { it.targetWord }.sortedBy { it },
            "the tuning gestures are not the head of these batches, so the rest is not untouched",
        )
        val unusedCzech = czech.drop(tuned.size)
        val english = batchesIn(enDir).flatMap { SwipeHarness.usable(parseZstBatch(it)) }
            .shuffled(Random(ENGLISH_SEED)).take(ENGLISH)

        val out = StringBuilder()
        out.appendLine("words stored ${stored.words.size}, tuning ${measured.size}, unused Czech ${unusedCzech.size}, English ${english.size}")

        val points = indexes.keys.flatMap { name -> WEIGHTS.map { Point(name, it) } }
        val floors = listOf(PruneTuning().minimumScore, 0f)
        val sweep = inParallel(points) { hits(measured, indexes.getValue(it.formula), it.weight, floors) }
        val baseline = Point(TODAY, SHIPPED_WEIGHT)
        val before = sweep.getValue(baseline)[0]
        out.appendLine("control: %.4f / %.4f, must be 0.6200 / 0.8094".format(rate(before.top1), rate(before.top3)))
        assertEquals("0.6200", "%.4f".format(java.util.Locale.ROOT, rate(before.top1)))
        assertEquals("0.8094", "%.4f".format(java.util.Locale.ROOT, rate(before.top3)))

        out.appendLine("formula      weight  top1   top3   top1 vs today          top3 vs today          top1@0 top3@0")
        for (point in points) {
            val (floored, free) = sweep.getValue(point)
            out.appendLine("%-12s %.2f  %.4f %.4f  %-22s %-22s %.4f %.4f".format(
                point.formula, point.weight, rate(floored.top1), rate(floored.top3),
                PairedComparison.of(before.top1, floored.top1), PairedComparison.of(before.top3, floored.top3),
                rate(free.top1), rate(free.top3)))
        }

        fun best(of: List<Point>) = of.maxWith(compareBy(
            { p: Point -> sweep.getValue(p)[0].top1.count { it } }, { p -> sweep.getValue(p)[0].top3.count { it } }))
        val leader = best(points.filter { it.formula != TODAY })
        val log = best(points.filter { it.formula == WordPrior.LOG_RANK.name })
        // Log rank does not depend on how a dictionary's author scaled the numbers, so it wins ties.
        val overLog = PairedComparison.of(sweep.getValue(log)[0].top1, sweep.getValue(leader)[0].top1)
        val chosen = if (overLog.p < 0.05) leader else log
        out.appendLine("leader $leader, best log rank $log, leader over log $overLog, chosen $chosen")

        for ((name, records) in listOf("unused Czech" to unusedCzech, "English" to english)) {
            val pair = inParallel(listOf(baseline, chosen, leader).distinct()) {
                hits(records, indexes.getValue(it.formula), it.weight, floors.take(1))
            }
            val old = pair.getValue(baseline)[0]
            // The leader is a second look at the same recordings, so its bar is 0.025, not 0.05.
            for (point in listOf(chosen, leader).distinct()) {
                val new = pair.getValue(point)[0]
                out.appendLine("%s, $point: top1 %.4f -> %.4f %s, top3 %.4f -> %.4f %s".format(
                name, rate(old.top1), rate(new.top1), PairedComparison.of(old.top1, new.top1),
                rate(old.top3), rate(new.top3), PairedComparison.of(old.top3, new.top3)))
            }
        }
        File(indexFile.parentFile, "word-prior-comparison.txt").writeText(out.toString())
    }

    /**
     * What words only the user has cost everyone else's. The recordings hold none, so 500 rare
     * dictionary words that nobody swiped stand in: taken out, and put back as learned ones.
     */
    @Test fun learnedWordsSpoilFewGestures() {
        val indexFile = env("SWIPE_SOURCED_INDEX") ?: return
        val gesturesFile = env("SWIPE_REAL_GESTURES") ?: return
        val index = SourcedIndex.read(indexFile, RealIndexFixture.SOURCED_FINGERPRINT)!!
            .index(WordPrior.SHIPPED, IndexBuilder.DEFAULT_CAP)
        val records = gesturesFile.inputStream().buffered().use { SwipeHarness.parse(it) }
            .let(::usableRecords).drop(RealIndexFixture.WARMUP)
        val targets = records.mapTo(HashSet()) { it.targetWord!!.lowercase() }
        val learned = index.words.takeLast(index.words.size / 3)
            .filter { it.word.lowercase() !in targets }.shuffled(Random(ENGLISH_SEED)).take(500)
            .mapTo(HashSet()) { it.word }
        val rest = WordIndex(index.words.filter { it.word !in learned }, learnedPrior = index.learnedPrior)

        val floors = listOf(PruneTuning().minimumScore)
        val cases = mapOf("in the dictionary" to index, "learned" to rest.withLearned(learned.toList()))
        val hits = inParallel(cases.keys.toList()) { hits(records, cases.getValue(it), ScoreWeights().prior, floors)[0] }
        val before = hits.getValue("in the dictionary")
        val after = hits.getValue("learned")
        File(indexFile.parentFile, "learned-words.txt").writeText(
            "learned prior %.4f, 500 words: top1 %.4f -> %.4f %s, top3 %.4f -> %.4f %s\n".format(
                index.learnedPrior, rate(before.top1), rate(after.top1), PairedComparison.of(before.top1, after.top1),
                rate(before.top3), rate(after.top3), PairedComparison.of(before.top3, after.top3)))
    }

    /** What ships today: an even rank in which words of equal frequency are ordered by a hash. */
    private fun todaysIndex(stored: SourcedIndex): WordIndex = RankPrior.merge(
        (0 until stored.sourceCount).map { source ->
            val words = stored.words.indices.filter { stored.frequency(it, source) != 0 }
                .map { stored.words[it] to stored.frequency(it, source) }
            RankPrior.of(words)
        },
        IndexBuilder.DEFAULT_CAP,
    )

    /** One decode serves every floor: the floor only drops candidates off the end of the list. */
    private fun hits(records: List<RecordedGesture>, index: WordIndex, weight: Float, floors: List<Float>): List<Hits> {
        val decoder = SwipeDecoder(index, ScoreWeights(prior = weight), PruneTuning(minimumScore = 0f))
        val keyMaps = KeyMaps()
        val out = floors.map { Hits(BooleanArray(records.size), BooleanArray(records.size)) }
        records.forEachIndexed { i, record ->
            val candidates = decoder.decode(record.points(), keyMaps.of(record), max = 3)
            floors.forEachIndexed { f, floor ->
                val offered = candidates.filter { it.score >= floor }
                out[f].top1[i] = offered.firstOrNull()?.word.equals(record.targetWord, ignoreCase = true)
                out[f].top3[i] = offered.any { it.word.equals(record.targetWord, ignoreCase = true) }
            }
        }
        return out
    }

    private fun rate(hits: BooleanArray) = hits.count { it }.toDouble() / hits.size

    /** Recall only, never timing, so running side by side cannot change the answer. */
    private fun <K, V> inParallel(keys: List<K>, work: (K) -> V): Map<K, V> {
        val pool = Executors.newFixedThreadPool(THREADS)
        try {
            val futures = keys.map { key -> key to pool.submit(Callable { work(key) }) }
            return futures.associate { (key, future) -> key to future.get() }
        } finally {
            pool.shutdown()
        }
    }

    private companion object {
        const val TODAY = "TODAY"
        const val SHIPPED_WEIGHT = 0.15f
        val THREADS = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 8)
        const val ENGLISH = 1000
        const val ENGLISH_SEED = 20261226
        val WEIGHTS = listOf(0f, 0.05f, 0.1f, 0.15f, 0.2f, 0.3f, 0.45f, 0.6f, 0.9f, 1.2f)
    }
}
